package worker;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;

import protocol.Response;
import protocol.Request;
import models.Store;
import models.Product;
import models.Order;
import mapreduce.MapTask;
import mapreduce.ReduceTask;
import enums.OrderStatus;

import java.io.File;
import org.json.JSONObject;
import org.json.JSONArray;
import utils.JsonParser;

/**
 * WorkerServer represents a worker node in the distributed system.
 * It listens for tasks from the Master server, processes them,
 * and returns results. Each worker can handle multiple tasks concurrently.
 */
public class WorkerServer {
    private static final int DEFAULT_PORT = 8090;  // Default worker port if config fails
    private final int port;  // Port loaded from configuration

    // In memory data structures for storing data
    private final Map<String, models.Store> storeMemory = new HashMap<>();
    private final Map<String, List<models.Product>> productMemory = new HashMap<>();
    private final Map<String, List<models.Order>> orderMemory = new HashMap<>();

    // Lock objects for thread synchronization
    private final Object storeLock = new Object();
    private final Object productLock = new Object();
    private final Object orderLock = new Object();

    /**
     * Constructor that loads port from configuration.
     * If no worker ID is provided, defaults to worker 0.
     */
    public WorkerServer() {
        this(0);  // Default to first worker
    }

    /**
     * Constructor that loads port from configuration based on worker ID.
     */
    public WorkerServer(int workerId) {
        // Load port from configuration file
        this.port = loadPortFromConfig(workerId);
    }

    /**
     * Loads the port number from the configuration file.
     * Falls back to default port + workerId if the configuration cannot be loaded.
     * 
     * @return The port number to use for the worker
     */
    private int loadPortFromConfig(int workerId) {
        Properties properties = new Properties();

        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")) {
            if (input == null) {
                System.out.println("Warning: config.properties not found, using default port: " + (DEFAULT_PORT + workerId));
                return DEFAULT_PORT + workerId;
            }

            properties.load(input);
            String portKey = "worker." + workerId + ".port";

            // Try to get specific worker port first, fall back to base worker port + ID
            if (properties.containsKey(portKey)) {
                return Integer.parseInt(properties.getProperty(portKey));
            } else {
                int basePort = Integer.parseInt(properties.getProperty("worker.base.port", String.valueOf(DEFAULT_PORT)));
                return basePort + workerId;
            }
        } catch (IOException | NumberFormatException e) {
            System.out.println("Warning: Error loading configuration, using default port: " + (DEFAULT_PORT + workerId));
            e.printStackTrace();
            return DEFAULT_PORT + workerId;
        }
    }

    /**
     * Loads sample data from JSON files
     */
    private void loadSampleData() {
        try {
            // Define the directory where sample store JSON files are located
            String sampleDataDir = System.getProperty("user.dir") + "/sample-data/stores";
            File dataDir = new File(sampleDataDir);

            // Check if directory exists
            if (!dataDir.exists() || !dataDir.isDirectory()) {
                System.out.println("Sample data directory not found: " + sampleDataDir);
                return;
            }

            // Process each JSON file in the directory
            File[] jsonFiles = dataDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".json"));

            if (jsonFiles == null || jsonFiles.length == 0) {
                System.out.println("No sample JSON files found in " + sampleDataDir);
                return;
            }

            // Process each store file
            for (File jsonFile : jsonFiles) {
                try {
                    // Use JsonParser to load the store data
                    JSONObject storeJson = utils.JsonParser.parseJsonFile(jsonFile.getPath());

                    // Extract store details from JSON
                    String storeName = storeJson.getString("storeName");
                    double latitude = storeJson.getDouble("latitude");
                    double longitude = storeJson.getDouble("longitude");
                    String foodCategory = storeJson.getString("foodCategory");
                    int stars = storeJson.getInt("stars");
                    int noOfVotes = storeJson.getInt("noOfVotes");
                    String storeLogo = storeJson.getString("storeLogo");
                    double revenue = storeJson.optDouble("totalRevenue", 0.0);

                    // Create store object
                    models.Store store = new models.Store(
                        storeName, latitude, longitude, foodCategory, 
                        stars, noOfVotes, storeLogo, new ArrayList<>(), revenue);

                    // Add products if they exist in the JSON
                    if (storeJson.has("Products")) {
                        JSONArray productsArray = storeJson.getJSONArray("Products");
                        List<models.Product> products = new ArrayList<>();

                        for (int i = 0; i < productsArray.length(); i++) {
                            JSONObject productJson = productsArray.getJSONObject(i);

                            String productName = productJson.getString("ProductName");
                            String productType = productJson.getString("ProductType");
                            int availableAmount = productJson.getInt("AvailableAmount");
                            double price = productJson.getDouble("Price");

                            products.add(new models.Product(productName, productType, availableAmount, price));
                        }

                        // Add products to store
                        store.setProducts(products);
                    }

                    // Add store to memory
                    synchronized (storeLock) {
                        storeMemory.put(storeName, store);
                        productMemory.put(storeName, new ArrayList<>(store.getProducts()));
                    }

                    System.out.println("Loaded store: " + storeName + " with " + 
                                     store.getProducts().size() + " products");

                } catch (Exception e) {
                    System.err.println("Error loading store from " + jsonFile + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("Error loading sample data: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Starts the worker server, listening for incoming task requests.
     * For each incoming connection, creates a new thread to handle the task.
     * This method runs indefinitely until an exception occurs.
     */
    public void start() {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Worker is running on port: " + port);

            // Continuously accept and process task requests
            while (true) {
                // Wait for a connection from the Master
                Socket clientSocket = serverSocket.accept();

                // Create a new thread to handle this task
                new Thread(new WorkerTask(clientSocket)).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * Inner class that handles individual task processing.
     * Each task runs in its own thread, allowing the worker to handle
     * multiple tasks concurrently.
     */
    private class WorkerTask implements Runnable {
        private Socket clientSocket;

        /**
         * Constructor initializes the task with a socket connection.
         */
        public WorkerTask(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        /**
         * The main execution method that handles a single task.
         * It reads the task from the input stream, processes it,
         * and writes the result to the output stream.
         */
        @Override
        public void run() {
            try (
                // Create streams for object serialization
                ObjectInputStream in = new ObjectInputStream(clientSocket.getInputStream());
                ObjectOutputStream out = new ObjectOutputStream(clientSocket.getOutputStream())
            ) {
                // Read the serialized task object from the Master
                Object task = in.readObject();
                 
                // Process the task received from the Master
                Object result = processTask(task);

                // Send the result back to the Master
                out.writeObject(result);
                out.flush();
            } catch (IOException | ClassNotFoundException e) {
                // Handle exceptions such as connection problems or serialization issues
                e.printStackTrace();
            } finally {
                // Ensure the socket is closed when done
                try {
                    clientSocket.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        /**
         * Performs the actual processing of the task.
         * This is where the business logic for handling different types of tasks
         * is being implemented (e.g., memory operations, calculations).
         * 
         * @return The result of processing the task
         */
        private Object processTask(Object task) {
            // Check if the task is a valid protocol.Request
            if (!(task instanceof protocol.Request)) {
                return new protocol.Response("ERROR", "Invalid task format", null);
            }

            protocol.Request request = (protocol.Request) task;
            String requestType = request.getRequestType();
            Object requestData = request.getData();

            try {
                System.out.println("Worker processing task: " + requestType);

                // Handle different task types
                switch (requestType) {
                    case "STORE_OPERATION":
                        // Handle store data operations (create, update, delete)
                        return handleStoreOperation(requestData);

                    case "PRODUCT_OPERATION":
                        // Handle product data operations
                        return handleProductOperation(requestData);

                    case "QUERY_OPERATION":
                        // Handle query operations (retrieving data)
                        return handleQueryOperation(requestData);

                    case "MAP_TASK":
                        // Handle map phase of MapReduce
                        if (requestData instanceof mapreduce.MapTask) {
                            return executeMapTask((mapreduce.MapTask) requestData);
                        }
                        break;

                    case "REDUCE_TASK":
                        // Handle reduce phase of MapReduce
                        if (requestData instanceof mapreduce.ReduceTask) {
                            return executeReduceTask((mapreduce.ReduceTask) requestData);
                        }
                        break;

                    case "ORDER_PROCESSING":
                        // Handle order processing tasks
                        return processOrderTask(requestData);

                    case "PRODUCT_SALES_ANALYSIS":
                        // Handle product sales analysis tasks
                        return productSalesAnalysis(requestData);

                    default:
                        return new protocol.Response("ERROR", "Unknown task type: " + requestType, null);
                }

                // If we reach here, the task data was invalid for the given task type
                return new protocol.Response("ERROR", "Invalid data for task type: " + requestType, null);

            } catch (Exception e) {
                // Log the exception and return an error response
                e.printStackTrace();
                return new protocol.Response("ERROR", "Error processing task: " + e.getMessage(), null);
            }
        }
    }

    /**
     * Processes store operations (add, update, delete)
     */
    private protocol.Response handleStoreOperation(Object data) {
        if (!(data instanceof Map)) {
            return new protocol.Response("ERROR", "Invalid store operation data format", null);
        }

        Map<String, Object> operationData = (Map<String, Object>) data;
        String operation = (String) operationData.get("operation");

        if (operation == null) {
            return new protocol.Response("ERROR", "Missing operation type", null);
        }

        // Use a synchronized block for thread-safe store operations
        synchronized (storeLock) {
            try {
                switch (operation) {
                    case "ADD":
                        // Extract the store object from the operation data
                        models.Store store = (models.Store) operationData.get("store");
                        if (store == null) {
                            return new protocol.Response("ERROR", "No store data provided", null);
                        }

                        // Check if store already exists
                        if (storeExists(store.getStoreName())) {
                            return new protocol.Response("ERROR", "Store already exists: " + store.getStoreName(), null);
                        }

                        // Add store to in memory database
                        boolean addSuccess = addStoreToMemory(store);
                        if (addSuccess) {
                            return new protocol.Response("OK", "Store added successfully", store.getStoreName());
                        } else {
                            return new protocol.Response("ERROR", "Failed to add store", null);
                        }

                    case "UPDATE":
                        models.Store updateStore = (models.Store) operationData.get("store");
                        if (updateStore == null) {
                            return new protocol.Response("ERROR", "No store data provided for update", null);
                        }

                        // Check if store exists
                        if (!storeExists(updateStore.getStoreName())) {
                            return new protocol.Response("ERROR", "Store not found: " + updateStore.getStoreName(), null);
                        }

                        // Update store in database
                        boolean updateSuccess = updateStoreInMemory(updateStore);
                        if (updateSuccess) {
                            return new protocol.Response("OK", "Store updated successfully", updateStore.getStoreName());
                        } else {
                            return new protocol.Response("ERROR", "Failed to update store", null);
                        }

                    case "DELETE":
                        String storeName = (String) operationData.get("storeName");
                        if (storeName == null || storeName.isEmpty()) {
                            return new protocol.Response("ERROR", "No store name provided for deletion", null);
                        }

                        // Check if store exists
                        if (!storeExists(storeName)) {
                            return new protocol.Response("ERROR", "Store not found: " + storeName, null);
                        }

                        // Delete store from database
                        boolean deleteSuccess = deleteStoreFromMemory(storeName);
                        if (deleteSuccess) {
                            return new protocol.Response("OK", "Store deleted successfully", storeName);
                        } else {
                            return new protocol.Response("ERROR", "Failed to delete store", null);
                        }

                    default:
                        return new protocol.Response("ERROR", "Unknown store operation: " + operation, null);
                }
            } catch (ClassCastException e) {
                return new protocol.Response("ERROR", "Invalid data format for operation: " + e.getMessage(), null);
            } catch (Exception e) {
                e.printStackTrace();
                return new protocol.Response("ERROR", "Error processing store operation: " + e.getMessage(), null);
            }
        }
    }

    /**
     * Helper method that checks if a store with the given name exists in the memory
     */
    private boolean storeExists(String storeName) {
        synchronized (storeLock) {
            return storeMemory.containsKey(storeName);
        }
    }

    /**
     * Helper method that adds a store to the memory
     */
    private boolean addStoreToMemory(models.Store store) {
        try {
            synchronized (storeLock) {
                storeMemory.put(store.getStoreName(), store);

                // Initialize product list for this store
                if (!productMemory.containsKey(store.getStoreName())) {
                    productMemory.put(store.getStoreName(), new ArrayList<>());
                }

                // Log the operation
                System.out.println("Added store: " + store.getStoreName());
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Helper method that updates a store in the memory
     */
    private boolean updateStoreInMemory(models.Store store) {
        try {
            synchronized (storeLock) {
                // Check if the store exists
                if (!storeMemory.containsKey(store.getStoreName())) {
                    return false;
                }

                // Update the store
                storeMemory.put(store.getStoreName(), store);

                // Log the operation
                System.out.println("Updated store: " + store.getStoreName());
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Helper method that deletes a store from the memory
     */
    private boolean deleteStoreFromMemory(String storeName) {
        try {
            synchronized (storeLock) {
                if (!storeMemory.containsKey(storeName)) {
                    return false;
                }

                // Remove the store and its products
                storeMemory.remove(storeName);
                productMemory.remove(storeName);

                // Log the operation
                System.out.println("Deleted store: " + storeName);
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Processes product operations (add, update, delete)
     */
    private protocol.Response handleProductOperation(Object data) {
        if (!(data instanceof Map)) {
            return new protocol.Response("ERROR", "Invalid product operation data format", null);
        }

        Map<String, Object> operationData = (Map<String, Object>) data;
        String operation = (String) operationData.get("operation");
        String storeName = (String) operationData.get("storeName");
        
        if (operation == null || storeName == null) {
            return new protocol.Response("ERROR", "Missing operation type or store name", null);
        }

        // First check if the store exists
        if (!storeExists(storeName)) {
            return new protocol.Response("ERROR", "Store not found: " + storeName, null);
        }

        // Use a synchronized block for thread-safe product operations
        synchronized (productLock) {
            try {
                switch (operation) {
                    case "ADD":
                        models.Product product = (models.Product) operationData.get("product");
                        if (product == null) {
                            return new protocol.Response("ERROR", "No product data provided", null);
                        }
                        
                        // Check if product already exists
                        if (productExists(storeName, product.getProductName())) {
                            return new protocol.Response("ERROR", "Product already exists: " + product.getProductName(), null);
                        }
                        
                        // Add product to database
                        if (addProductToMemory(storeName, product)) {
                            return new protocol.Response("OK", "Product added successfully", product.getProductName());
                        } else {
                            return new protocol.Response("ERROR", "Failed to add product", null);
                        }

                    case "UPDATE":
                        models.Product updateProduct = (models.Product) operationData.get("product");
                        if (updateProduct == null) {
                            return new protocol.Response("ERROR", "No product data provided for update", null);
                        }
                        
                        // Check if product exists
                        if (!productExists(storeName, updateProduct.getProductName())) {
                            return new protocol.Response("ERROR", "Product not found: " + updateProduct.getProductName(), null);
                        }
                        
                        // Update product in database
                        if (updateProductInMemory(storeName, updateProduct)) {
                            return new protocol.Response("OK", "Product updated successfully", updateProduct.getProductName());
                        } else {
                            return new protocol.Response("ERROR", "Failed to update product", null);
                        }

                    case "DELETE":
                        String productName = (String) operationData.get("productName");
                        if (productName == null || productName.isEmpty()) {
                            return new protocol.Response("ERROR", "No product name provided for deletion", null);
                        }
                        
                        // Check if product exists
                        if (!productExists(storeName, productName)) {
                            return new protocol.Response("ERROR", "Product not found: " + productName, null);
                        }
                        
                        // Delete product from database
                        if (deleteProductFromMemory(storeName, productName)) {
                            return new protocol.Response("OK", "Product deleted successfully", productName);
                        } else {
                            return new protocol.Response("ERROR", "Failed to delete product", null);
                        }

                    default:
                        return new protocol.Response("ERROR", "Unknown product operation: " + operation, null);
                }
            } catch (ClassCastException e) {
                return new protocol.Response("ERROR", "Invalid data format for product operation: " + e.getMessage(), null);
            } catch (Exception e) {
                e.printStackTrace();
                return new protocol.Response("ERROR", "Error processing product operation: " + e.getMessage(), null);
            }
        }
    }

    /**
     * Helper method that checks if a product exists in the given store in the memory
     */
    private boolean productExists(String storeName, String productName) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.get(storeName);
            if (products == null) {
                return false;
            }
            
            return products.stream()
                    .anyMatch(p -> p.getProductName().equals(productName));
        }
    }

    /**
     * Helper method that adds a product to the memory
     */
    private boolean addProductToMemory(String storeName, models.Product product) {
        try {
            synchronized (productLock) {
                List<models.Product> products = productMemory.get(storeName);
                if (products == null) {
                    products = new ArrayList<>();
                    productMemory.put(storeName, products);
                }
                
                products.add(product);
                System.out.println("Added product: " + product.getProductName() + " to store: " + storeName);
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Helper method that updates a product in the memory
     */
    private boolean updateProductInMemory(String storeName, models.Product updatedProduct) {
        try {
            synchronized (productLock) {
                List<models.Product> products = productMemory.get(storeName);
                if (products == null) {
                    return false;
                }
                
                // Find and replace the product
                for (int i = 0; i < products.size(); i++) {
                    if (products.get(i).getProductName().equals(updatedProduct.getProductName())) {
                        products.set(i, updatedProduct);
                        System.out.println("Updated product: " + updatedProduct.getProductName() + " in store: " + storeName);
                        return true;
                    }
                }
                
                return false;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Helper method that deletes a product from the memory
     */
    private boolean deleteProductFromMemory(String storeName, String productName) {
        try {
            synchronized (productLock) {
                List<models.Product> products = productMemory.get(storeName);
                if (products == null) {
                    return false;
                }
                
                // Find and remove the product
                boolean removed = products.removeIf(p -> p.getProductName().equals(productName));
                if (removed) {
                    System.out.println("Deleted product: " + productName + " from store: " + storeName);
                }
                return removed;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Processes query operations (get stores, get products)
     */
    private protocol.Response handleQueryOperation(Object data) {
        if (!(data instanceof String)) {
            return new protocol.Response("ERROR", "Invalid query format", null);
        }

        String query = (String) data;
        
        try {
            if (query.equals("GET_ALL_STORES")) {
                // Return all stores as maps
                synchronized (storeLock) {
                    List<Map<String, Object>> storesList = new ArrayList<>();

                    for (models.Store store : storeMemory.values()) {
                        Map<String, Object> storeMap = convertStoreToMap(store);

                        // Include product summary counts
                        synchronized (productLock) {
                            List<models.Product> storeProducts = productMemory.getOrDefault(store.getStoreName(), new ArrayList<>());
                            storeMap.put("productCount", storeProducts.size());
                        }

                        storesList.add(storeMap);
                    }

                    return new protocol.Response("OK", "Stores retrieved successfully", storesList);
                }
            }
            else if (query.startsWith("GET_STORE_")) {
                // Get a specific store and its products
                String storeName = query.substring("GET_STORE_".length());

                synchronized (storeLock) {
                    if (!storeMemory.containsKey(storeName)) {
                        return new protocol.Response("ERROR", "Store not found: " + storeName, null);
                    }

                    models.Store store = storeMemory.get(storeName);
                    Map<String, Object> storeMap = convertStoreToMap(store);

                    // Add products to the map
                    List<Map<String, Object>> productsList = new ArrayList<>();
                    synchronized (productLock) {
                        List<models.Product> products = productMemory.getOrDefault(storeName, new ArrayList<>());
                        for (models.Product product : products) {
                            productsList.add(convertProductToMap(product));
                        }
                    }

                    storeMap.put("products", productsList);
                    return new protocol.Response("OK", "Store retrieved successfully", storeMap);
                }
            }
            else if (query.equals("GET_ALL_ORDERS")) {
                // Get all orders (for admin/analytics)
                synchronized (orderLock) {
                    List<Map<String, Object>> ordersList = new ArrayList<>();

                    for (List<models.Order> orderList : orderMemory.values()) {
                        for (models.Order order : orderList) {
                            // Convert each order to a map like we did with stores and products
                            Map<String, Object> orderMap = convertOrderToMap(order);
                            ordersList.add(orderMap);
                        }
                    }
                    
                    return new protocol.Response("OK", "Orders retrieved successfully", ordersList);
                }
            }
            
            return new protocol.Response("ERROR", "Unknown query: " + query, null);
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", "Error processing query: " + e.getMessage(), null);
        }
    }
    
    /**
     * Helper method that converts a Store model to a simple Map for client-side consumption
     */
    private Map<String, Object> convertStoreToMap(models.Store store) {
        Map<String, Object> storeMap = new HashMap<>();
        storeMap.put("storeName", store.getStoreName());
        storeMap.put("latitude", store.getLatitude());
        storeMap.put("longitude", store.getLongitude());
        storeMap.put("foodCategory", store.getFoodCategory());
        storeMap.put("stars", store.getStars());
        storeMap.put("noOfVotes", store.getNoOfVotes());
        storeMap.put("storeLogo", store.getStoreLogo());
        return storeMap;
    }

    /**
     * Helper method that converts a Product to a simple Map
     */
    private Map<String, Object> convertProductToMap(models.Product product) {
        Map<String, Object> productMap = new HashMap<>();
        productMap.put("productName", product.getProductName());
        productMap.put("type", product.getProductType());
        productMap.put("availableAmount", product.getAvailableAmount());
        productMap.put("price", product.getPrice());
        return productMap;
    }

    /**
     * Helper method that converts an Order to a simple Map
     */
    private Map<String, Object> convertOrderToMap(models.Order order) {
        Map<String, Object> orderMap = new HashMap<>();
        orderMap.put("orderId", order.getOrderId());
        orderMap.put("customerId", order.getCustomerId());
        orderMap.put("storeId", order.getStoreId());

        // Add order items list if needed
        List<Map<String, Object>> itemsList = new ArrayList<>();
        for (models.Order.OrderItem item : order.getItems()) {
            Map<String, Object> itemMap = new HashMap<>();
            itemMap.put("productName", item.getProductName());
            itemMap.put("quantity", item.getQuantity());
            itemMap.put("price", item.getPrice());
            itemsList.add(itemMap);
        }
        orderMap.put("items", itemsList);
        orderMap.put("totalAmount", order.getTotalAmount());
        orderMap.put("orderStatus", order.getOrderStatus());

        return orderMap;
    }

    /**
     * Executes a map task as part of a MapReduce operation
     */
    private Object executeMapTask(mapreduce.MapTask mapTask) {
        try {
            // Execute the map function and get intermediate results
            Map<String, List<String>> result = mapTask.execute();

            // Return success response with the intermediate data
            return new protocol.Response("OK", 
                    "Map task completed: " + mapTask.getTaskId(), 
                    result);
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", 
                    "Map task execution failed: " + e.getMessage(), 
                    null);
        }
    }

    /**
     * Executes a reduce task as part of a MapReduce operation
     */
    private Object executeReduceTask(mapreduce.ReduceTask reduceTask) {
        try {
            // Execute the reduce function and get results
            Map<String, List<String>> result = reduceTask.execute();
            
            // Return success response with the reduced data
            return new protocol.Response("OK", 
                    "Reduce task completed: " + reduceTask.getTaskId(),
                    result);
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", 
                    "Reduce task execution failed: " + e.getMessage(), 
                    null);
        }
    }

    /**
     * Processes an order task (place order, update order status)
     */
    private protocol.Response processOrderTask(Object data) {
        synchronized (orderLock) {
            try {
                if (data instanceof models.Order) {
                    // Handle new order placement
                    models.Order order = (models.Order) data;
                    String storeId = order.getStoreId();

                    // Validate store exists
                    if (!storeExists(storeId)) {
                        return new protocol.Response("ERROR", "Store not found: " + storeId, null);
                    }

                    // Check product availability
                    String unavailableProduct = checkProductAvailability(storeId, order.getItems());
                    if (unavailableProduct != null) {
                        return new protocol.Response("ERROR", "Product not available: " + unavailableProduct, null);
                    }

                    // Update product quantities
                    updateProductQuantities(storeId, order.getItems());

                    // Update store revenue
                    synchronized(storeLock) {
                        models.Store store = storeMemory.get(storeId);
                        if (store != null) {
                            store.addRevenue(order.getTotalAmount());
                            System.out.println("Updated revenue for store " + storeId + ": + " + order.getTotalAmount());
                        }
                    }

                    // Store the order in memory
                    if (!orderMemory.containsKey(storeId)) {
                        orderMemory.put(storeId, new ArrayList<>());
                    }
                    orderMemory.get(storeId).add(order);

                    // Log the new order
                    System.out.println("New order placed: " + order.getOrderId() + " for store: " + storeId);

                    // Return success response with order ID
                    return new protocol.Response("OK", "Order processed successfully", order.getOrderId());
                }
                else if (data instanceof Map) {
                    // Handle order status update
                    Map<String, Object> orderUpdate = (Map<String, Object>) data;
                    String orderId = (String) orderUpdate.get("orderId");
                    String storeId = (String) orderUpdate.get("storeId");
                    String newStatusStr = (String) orderUpdate.get("status");

                    if (orderId == null || storeId == null || newStatusStr == null) {
                        return new protocol.Response("ERROR", "Missing required fields for order update", null);
                    }

                    // Convert the string to enum
                    enums.OrderStatus newStatusEnum;
                    try {
                        newStatusEnum = enums.OrderStatus.valueOf(newStatusStr);
                    } catch (IllegalArgumentException e) {
                        return new protocol.Response("ERROR", "Invalid order status: " + newStatusStr, null);
                    }

                    // Find and update the order
                    boolean updated = false;

                    if (orderMemory.containsKey(storeId)) {
                        for (models.Order order : orderMemory.get(storeId)) {
                            if (order.getOrderId().equals(orderId)) {
                                // Check if status transition is valid
                                if (!isValidStatusTransition(order.getOrderStatus(), newStatusEnum)) {
                                    return new protocol.Response("ERROR", "Invalid status transition from " + order.getOrderStatus().toString() + " to " + newStatusEnum.getStatus(), null);
                                }

                                // Handle canceled orders (return products to inventory)
                                if (newStatusEnum == enums.OrderStatus.CANCELLED && order.getOrderStatus() != enums.OrderStatus.DELIVERED) {
                                    returnProductsToInventory(storeId, order.getItems());
                                }

                                // Update the status
                                order.setOrderStatus(newStatusEnum);
                                updated = true;

                                // Log the status update
                                System.out.println("Order " + orderId + " status updated to: " + newStatusEnum.getStatus());
                                break;
                            }
                        }
                    }

                    if (updated) {
                        return new protocol.Response("OK", "Order status updated successfully", orderId);
                    } else {
                        return new protocol.Response("ERROR", "Order not found: " + orderId, null);
                    }
                }

                // Invalid data type
                return new protocol.Response("ERROR", "Invalid order data type", null);

            } catch (Exception e) {
                e.printStackTrace();
                return new protocol.Response("ERROR", "Error processing order: " + e.getMessage(), null);
            }
        }
    }

    /**
     * Checks if all products in an order are available in sufficient quantity
     * and returns null if all products are available, or the name of the first unavailable product
     */
    private String checkProductAvailability(String storeId, List<models.Order.OrderItem> items) {
        synchronized (productLock) {
            List<models.Product> storeProducts = productMemory.getOrDefault(storeId, new ArrayList<>());

            // Create a map for quicker product lookup
            Map<String, models.Product> productMap = new HashMap<>();
            for (models.Product product : storeProducts) {
                productMap.put(product.getProductName(), product);
            }

            // Check each ordered item
            for (models.Order.OrderItem item : items) {
                models.Product product = productMap.get(item.getProductName());

                if (product == null) {
                    return item.getProductName();  // Product not found
                }

                if (product.getAvailableAmount() < item.getQuantity()) {
                    return item.getProductName();  // Insufficient quantity
                }
            }

            return null;  // All products are available
        }
    }

    /**
     * Updates product quantities when an order is placed
     */
    private void updateProductQuantities(String storeId, List<models.Order.OrderItem> items) {
        synchronized (productLock) {
            List<models.Product> storeProducts = productMemory.get(storeId);

            if (storeProducts == null) return;

            for (models.Order.OrderItem item : items) {
                for (int i = 0; i < storeProducts.size(); i++) {
                    models.Product product = storeProducts.get(i);

                    if (product.getProductName().equals(item.getProductName())) {
                        // Create a new product with updated quantity to maintain immutability
                        models.Product updatedProduct = new models.Product(
                            product.getProductName(),
                            product.getProductType(),
                            product.getAvailableAmount() - item.getQuantity(),
                            product.getPrice()
                        );

                        // Update the product in the list
                        storeProducts.set(i, updatedProduct);
                        break;
                    }
                }
            }
        }
    }

    /**
     * Returns products to inventory when an order is canceled
     */
    private void returnProductsToInventory(String storeId, List<models.Order.OrderItem> items) {
        synchronized (productLock) {
            List<models.Product> storeProducts = productMemory.get(storeId);

            if (storeProducts == null) return;

            for (models.Order.OrderItem item : items) {
                for (int i = 0; i < storeProducts.size(); i++) {
                    models.Product product = storeProducts.get(i);

                    if (product.getProductName().equals(item.getProductName())) {
                        // Create a new product with updated quantity to maintain immutability
                        models.Product updatedProduct = new models.Product(
                            product.getProductName(),
                            product.getProductType(),
                            product.getAvailableAmount() + item.getQuantity(),
                            product.getPrice()
                        );

                        // Update the product in the list
                        storeProducts.set(i, updatedProduct);
                        break;
                    }
                }
            }
        }
    }

    /**
     * Validates if a status transition is allowed
     * This enforces the order state machine:
     * PENDING -> PROCESSING -> DELIVERING -> DELIVERED
     * PENDING/PROCESSING/DELIVERING -> CANCELED
     */
    private boolean isValidStatusTransition(enums.OrderStatus currentStatus, enums.OrderStatus newStatus) {
        if (currentStatus == null || newStatus == null) {
            return false;
        }

        // Allow any status to stay the same
        if (currentStatus.equals(newStatus)) {
            return true;
        }

        // Define the allowed transitions
        switch (currentStatus) {
            case PENDING:
                return newStatus == enums.OrderStatus.CONFIRMED || newStatus == enums.OrderStatus.CANCELLED;
            case CONFIRMED:
                return newStatus == enums.OrderStatus.SHIPPED || newStatus == enums.OrderStatus.CANCELLED;
            case SHIPPED:
                return newStatus == enums.OrderStatus.DELIVERED || newStatus == enums.OrderStatus.CANCELLED;
            case DELIVERED:
                return false;  // Delivered is a final state
            case CANCELLED:
                return false;  // Cancelled is a final state
            default:
                return false;
        }
    }

    /**
     * Performs product sales analysis on the provided data
     * This method calculates total sales for each product across all orders.
     */
    private protocol.Response productSalesAnalysis(Object data) {
        try {
            // Map to store total sales for each product
            Map<String, Double> productSales = new HashMap<>();
            // Map to store total quantity sold for each product
            Map<String, Integer> productQuantities = new HashMap<>();

            synchronized (orderLock) {
                // Iterate over all orders in all stores
                for (List<models.Order> orderList : orderMemory.values()) {
                    for (models.Order order : orderList) {
                        // Skip canceled or failed orders
                        if ("CANCELED".equals(order.getOrderStatus()) || "FAILED".equals(order.getOrderStatus())) {
                            continue;
                        }

                        // Process each order item
                        for (models.Order.OrderItem item : order.getItems()) {
                            String productName = item.getProductName();
                            double itemTotal = item.getPrice() * item.getQuantity();
                            int itemQuantity = item.getQuantity();

                            // Update sales
                            productSales.put(
                                productName, 
                                productSales.getOrDefault(productName, 0.0) + itemTotal
                            );

                            // Update quantities
                            productQuantities.put(
                                productName, 
                                productQuantities.getOrDefault(productName, 0) + itemQuantity
                            );
                        }
                    }
                }
            }

            // Create result structure with sales data
            Map<String, Object> analysisResult = new HashMap<>();

            // Convert product sales to a list of maps for easier client-side handling
            List<Map<String, Object>> salesDetails = new ArrayList<>();
            for (String productName : productSales.keySet()) {
                Map<String, Object> productDetail = new HashMap<>();
                productDetail.put("productName", productName);
                productDetail.put("totalSales", productSales.get(productName));
                productDetail.put("quantitySold", productQuantities.get(productName));
                salesDetails.add(productDetail);
            }

            // Sort by total sales (highest first)
            salesDetails.sort((a, b) -> Double.compare((Double)b.get("totalSales"), (Double)a.get("totalSales")));

            // Add the sorted list to the result
            analysisResult.put("salesByProduct", salesDetails);

            // Add summary statistics
            double totalSales = productSales.values().stream().mapToDouble(Double::doubleValue).sum();
            int totalItems = productQuantities.values().stream().mapToInt(Integer::intValue).sum();
            analysisResult.put("totalSales", totalSales);
            analysisResult.put("totalItemsSold", totalItems);
            analysisResult.put("productCount", productSales.size());

            // Include timestamp of analysis
            analysisResult.put("analysisTimestamp", System.currentTimeMillis());

            return new protocol.Response("OK", "Sales analysis completed", analysisResult);
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", "Sales analysis failed: " + e.getMessage(), null);
        }
    }

    /**
     * Main entry point for running a worker server.
     */
    public static void main(String[] args) {
        try {
            // Start multiple worker servers based on config
            Properties config = new Properties();
            try (InputStream input = WorkerServer.class.getClassLoader().getResourceAsStream("config.properties")) {
                config.load(input);
            } catch (IOException e) {
                System.err.println("Unable to load configuration: " + e.getMessage());
            }

            // Get the worker servers count from the config file
            int workerCount = Integer.parseInt(config.getProperty("worker.count", "5"));

            for (int i = 0; i < workerCount; i++) {
                final int workerId = i;
                new Thread(() -> {
                    try {
                        WorkerServer worker = new WorkerServer(workerId);
                        worker.loadSampleData();  // Call instance method on the instance
                        worker.start();
                    } catch (Exception e) {
                        System.err.println("Error starting worker " + workerId + ": " + e.getMessage());
                    }
                }).start();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

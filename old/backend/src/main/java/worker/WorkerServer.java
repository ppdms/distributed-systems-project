package worker;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import mapreduce.MapContext;
import mapreduce.Mapper;
import models.Store;
import enums.PriceCategory;

/**
 * WorkerServer represents a worker node in the distributed system.
 * It listens for tasks from the Master server, processes them,
 * and returns results. Each worker can handle multiple tasks concurrently.
 */
public class WorkerServer {
    private static final int DEFAULT_PORT = 8090;  // Default worker port if config fails
    private final int port;  // Port loaded from configuration

    // Shared in‑memory data for all WorkerServer instances
    private static final Map<String, models.Store> storeMemory = new HashMap<>();
    private static final Map<String, List<models.Product>> productMemory = new HashMap<>();
    private static final Map<String, List<models.Order>> orderMemory = new HashMap<>();

    // Shared locks
    private static final Object storeLock = new Object();
    private static final Object productLock = new Object();
    private static final Object orderLock = new Object();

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
     * Loads sample data from JSON files into memory.
     */
    private static void loadSampleData() {
        try {
            String sampleDataDir = System.getProperty("user.dir") + "/sample-data/stores";
            List<Store> stores = utils.DataLoader.loadStoresFromDirectory(sampleDataDir);
            if (stores.isEmpty()) {
                System.out.println("No stores loaded from " + sampleDataDir);
                return;
            }

            for (Store store : stores) {
                synchronized (storeLock) {
                    storeMemory.put(store.getStoreName(), store);
                    productMemory.put(store.getStoreName(), new ArrayList<>(store.getProducts()));
                }
                System.out.println("Loaded store: " + store.getStoreName()
                                   + " with " + store.getProducts().size() + " products");
            }
            System.out.println("Successfully loaded " + stores.size() + " stores with sample data");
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

            while (true) {
                Socket clientSocket = serverSocket.accept();
                // ensure the socket stays open for long‐lived Object streams
                clientSocket.setKeepAlive(true);
                clientSocket.setTcpNoDelay(true);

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
                ObjectInputStream in  = new ObjectInputStream(clientSocket.getInputStream());
                ObjectOutputStream out = new ObjectOutputStream(clientSocket.getOutputStream());
            ) {
                // keep serving until master closes
                while (true) {
                    Object task;
                    try {
                        task = in.readObject();
                    } catch (java.io.EOFException eof) {
                        break; // master closed
                    }
                    Object result = processTask(task);
                    out.writeObject(result);
                    out.flush();
                }
            } catch (IOException | ClassNotFoundException e) {
                e.printStackTrace();
            } finally {
                try { clientSocket.close(); }
                catch (IOException ignore) {}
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

                    case "FILTER_STORES":
                        if (!(requestData instanceof Map)) {
                            return new protocol.Response("ERROR", "Invalid filter criteria format", null);
                        }
                        @SuppressWarnings("unchecked")
                        Map<String,Object> criteria = (Map<String,Object>) requestData;
                        return handleFilterStores(criteria);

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
     * Checks if a store with the given name exists in memory.
     */
    private boolean storeExists(String storeName) {
        synchronized (storeLock) {
            return storeMemory.containsKey(storeName);
        }
    }

    /**
     * Helper method that adds a store to in-memory data structures.
     */
    private boolean addStoreToMemory(models.Store store) {
        try {
            synchronized (storeLock) {
                storeMemory.put(store.getStoreName(), store);

                // Initialize product list for this store if missing
                if (!productMemory.containsKey(store.getStoreName())) {
                    productMemory.put(store.getStoreName(), new ArrayList<>());
                }

                System.out.println("Added store: " + store.getStoreName());
                return true;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Helper method that updates a store in memory.
     */
    private boolean updateStoreInMemory(models.Store store) {
        synchronized (storeLock) {
            if (!storeMemory.containsKey(store.getStoreName())) {
                return false;
            }
            storeMemory.put(store.getStoreName(), store);
            System.out.println("Updated store: " + store.getStoreName());
            return true;
        }
    }

    /**
     * Helper method that deletes a store from memory.
     * Also removes its product list to keep data consistent.
     */
    private boolean deleteStoreFromMemory(String storeName) {
        synchronized (storeLock) {
            if (!storeMemory.containsKey(storeName)) {
                return false;
            }
            storeMemory.remove(storeName);

            // Also remove products for this store
            productMemory.remove(storeName);
            System.out.println("Deleted store: " + storeName);
            return true;
        }
    }

    /**
     * Processes store operations (add, update, delete).
     * Ensures thread safety by synchronizing on storeLock.
     */
    private protocol.Response handleStoreOperation(Object data) {
        if (!(data instanceof Map)) {
            return new protocol.Response("ERROR", "Invalid store operation data format", null);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> storeData = (Map<String, Object>) data;
        String operation = (String) storeData.get("operation"); // e.g., "ADD", "UPDATE", "DELETE"
        String storeName = (String) storeData.get("storeName");

        if (operation == null || storeName == null) {
            return new protocol.Response("ERROR", "Missing required fields for store operation", null);
        }

        try {
            // Use combined lock for operations affecting both store and product lists
            // Or carefully manage nested locks if absolutely necessary
            synchronized(storeLock) { // Outer lock for store existence check/add/remove
                switch(operation.toUpperCase()) {
                    case "ADD":
                        if (storeMemory.containsKey(storeName)) {
                            return new protocol.Response("ERROR", "Store already exists", null);
                        }
                        // Extract the Store object sent by the ManagerConsole
                        if (!storeData.containsKey("store") || !(storeData.get("store") instanceof models.Store)) {
                            return new protocol.Response("ERROR", "Missing or invalid store object in request", null);
                        }
                        models.Store storeToAdd = (models.Store) storeData.get("store");

                        // Ensure products list is initialized if null (though DataLoader should handle this)
                        if (storeToAdd.getProducts() == null) {
                            storeToAdd.setProducts(new ArrayList<>());
                        }
                        List<models.Product> productsList = new ArrayList<>(storeToAdd.getProducts());

                        // Re-calculate price category based on products in the received object,
                        // as the one calculated by the client might not be trusted or up-to-date.
                        // Or, trust the client's calculation if available and needed.
                        // For now, let's use the store object's data directly.
                        // Note: The Store object sent by ManagerConsole doesn't include priceCategory yet.
                        // We might need to calculate it here or ensure ManagerConsole sends it.
                        // Let's assume the Store object has all necessary fields populated by DataLoader.

                        models.Store newStore = new models.Store(
                            storeToAdd.getStoreName(),  // Use name from object
                            storeToAdd.getLatitude(),
                            storeToAdd.getLongitude(),
                            storeToAdd.getFoodCategory(),
                            storeToAdd.getStars(),
                            storeToAdd.getNoOfVotes(),
                            storeToAdd.getStoreLogo(),
                            productsList,  // Use the validated/copied product list
                            0.0,  // Initial totalRevenue set by worker
                            storeToAdd.getPriceCategory()  // Use price category from the incoming object
                        );

                        // Add store to memory
                        storeMemory.put(storeName, newStore);
                        // Add products to productMemory separately under productLock
                        synchronized(productLock) {
                            // Ensure products passed in constructor are used
                            productMemory.put(storeName, new ArrayList<>(newStore.getProducts()));
                        }
                        return new protocol.Response("OK", "Store added successfully", null);

                    case "UPDATE":
                         if (!storeMemory.containsKey(storeName)) {
                            return new protocol.Response("ERROR", "Store not found for update", null);
                         }
                         models.Store existingStore = storeMemory.get(storeName);
                         // Update fields based on storeData... 
                         if (storeData.containsKey("Latitude")) existingStore.setLatitude(((Number)storeData.get("Latitude")).doubleValue());
                         if (storeData.containsKey("Longitude")) existingStore.setLongitude(((Number)storeData.get("Longitude")).doubleValue());
                         if (storeData.containsKey("FoodCategory")) existingStore.setFoodCategory((String)storeData.get("FoodCategory"));
                         if (storeData.containsKey("Stars")) existingStore.setStars(((Number)storeData.get("Stars")).doubleValue());
                         if (storeData.containsKey("NoOfVotes")) existingStore.setNoOfVotes(((Number)storeData.get("NoOfVotes")).intValue());
                         if (storeData.containsKey("StoreLogo")) existingStore.setStoreLogo((String)storeData.get("StoreLogo"));
                         // Note: Updating products list here is complex, usually handled via ProductOperations
                         
                         storeMemory.put(storeName, existingStore); // Re-put the updated store
                         return new protocol.Response("OK", "Store updated successfully", null);

                    case "DELETE":
                        if (deleteStoreFromMemory(storeName)) {
                            return new protocol.Response("OK", "Store deleted successfully", null);
                        } else {
                            return new protocol.Response("ERROR", "Failed to delete store (not found?)", null);
                        }
                    default:
                         return new protocol.Response("ERROR", "Unknown store operation: " + operation, null);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", "Error processing store operation: " + e.getMessage(), null);
        }
    }

    /**
     * Checks whether a product with the given name exists in the specified store.
     */
    private boolean productExists(String storeName, String productName) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.get(storeName);
            return products != null && products.stream()
                    .anyMatch(p -> p.getProductName().equals(productName));
        }
    }

    /**
     * Adds a product to a store's product list in memory.
     */
    private boolean addProductToMemory(String storeName, models.Product product) {
        synchronized (productLock) {
            productMemory.computeIfAbsent(storeName, k -> new ArrayList<>()).add(product);
            return true; // Assume success if no exception
        }
    }

    /**
     * Updates an existing product in the specified store.
     */
    private boolean updateProductInMemory(String storeName, models.Product updatedProductData) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.get(storeName);
            if (products == null) return false;

            for (int i = 0; i < products.size(); i++) {
                models.Product currentProduct = products.get(i);
                if (currentProduct.getProductName().equals(updatedProductData.getProductName())) {
                    // Update fields if new values are provided 
                    if (updatedProductData.getAvailableAmount() >= 0) {
                        currentProduct.setAvailableAmount(updatedProductData.getAvailableAmount());
                    }
                    if (updatedProductData.getPrice() >= 0) {
                        currentProduct.setPrice(updatedProductData.getPrice());
                    }
                    if (updatedProductData.getProductType() != null) {
                       currentProduct.setProductType(updatedProductData.getProductType());
                    }
                    products.set(i, currentProduct); // Update the list
                    return true;
                }
            }
            return false; // Product not found
        }
    }

    /**
     * Deletes (marks as inactive) a product from a store's product list in memory.
     */
    private boolean deactivateProductInMemory(String storeName, String productName) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.get(storeName);
            if (products == null) {
                return false; // Store or product list not found
            }
            for (models.Product product : products) {
                if (product.getProductName().equals(productName)) {
                    if (product.isActive()) {
                        product.setActive(false);
                        return true; // Marked as inactive
                    }
                    return false; // Already inactive
                }
            }
            return false; // Product not found
        }
    }

    /**
     * Processes product operations (add, update, remove/deactivate)
     */
    private protocol.Response handleProductOperation(Object data) {
        if (!(data instanceof Map)) {
            return new protocol.Response("ERROR", "Invalid product operation data format", null);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> productData = (Map<String, Object>) data;
        String operation = (String) productData.get("operation"); // e.g., "ADD", "UPDATE", "REMOVE"
        String storeName = (String) productData.get("storeName");
        String productName = (String) productData.get("productName");

        if (operation == null || storeName == null || productName == null) {
            return new protocol.Response("ERROR", "Missing required fields for product operation", null);
        }

        try {
            // Ensure the store exists before product operations (except maybe ADD?)
            // synchronized (storeLock) { // Avoid nested locks if possible or manage carefully
            //     if (!storeMemory.containsKey(storeName) && !operation.equalsIgnoreCase("ADD")) { // Check might be needed depending on requirements
            //         return new protocol.Response("ERROR", "Store not found for product operation: " + storeName, null);
            //     }
            // }
            
            synchronized (productLock) { // Ensure thread safety for product operations
                switch (operation.toUpperCase()) {
                    case "ADD":
                        // Check if product already exists (and is inactive?)
                        if (productExists(storeName, productName, true)) { // Check includes inactive
                           // Decide whether to reactivate or reject
                           return new protocol.Response("ERROR", "Product already exists (potentially inactive)", null);
                        }
                        // Extract product details from data
                        String productType = (String) productData.get("productType");
                        int availableAmount = ((Number) productData.get("availableAmount")).intValue();
                        double price = ((Number) productData.get("price")).doubleValue();
                        models.Product newProduct = new models.Product(productName, productType, availableAmount, price);
                        // newProduct is active by default constructor
                        if (addProductToMemory(storeName, newProduct)) {
                            return new protocol.Response("OK", "Product added successfully", null);
                        } else {
                            // This might happen if the store doesn't exist in productMemory map yet
                            return new protocol.Response("ERROR", "Failed to add product (store product list not found?)", null);
                        }

                    case "UPDATE":
                        // Extract details to update (amount, price, etc.)
                        models.Product updatedProductData = new models.Product(productName,
                            (String) productData.getOrDefault("productType", null), // Use null to indicate no change
                            ((Number) productData.getOrDefault("availableAmount", -1)).intValue(),
                            ((Number) productData.getOrDefault("price", -1.0)).doubleValue()
                        );
                         // Optionally allow updating isActive status via update?
                        // if (productData.containsKey("isActive")) {
                        //    updatedProductData.setActive((Boolean)productData.get("isActive"));
                        // }
                        if (updateProductInMemory(storeName, updatedProductData)) {
                            return new protocol.Response("OK", "Product updated successfully", null);
                        } else {
                            return new protocol.Response("ERROR", "Failed to update product (not found?)", null);
                        }

                    case "REMOVE": // This now means deactivate
                        if (deactivateProductInMemory(storeName, productName)) {
                            return new protocol.Response("OK", "Product deactivated successfully", null);
                        } else {
                            return new protocol.Response("ERROR", "Failed to deactivate product (not found or already inactive?)", null);
                        }

                    default:
                        return new protocol.Response("ERROR", "Unknown product operation: " + operation, null);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", "Error processing product operation: " + e.getMessage(), null);
        }
    }

    // Overload productExists to check active status
    private boolean productExists(String storeName, String productName, boolean includeInactive) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.get(storeName);
            if (products == null) return false;
            for (models.Product p : products) {
                if (p.getProductName().equals(productName)) {
                    return includeInactive || p.isActive();
                }
            }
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
        boolean isManagerQuery = query.contains("_MANAGER"); // Simple flag check in query string
        query = query.replace("_MANAGER", ""); // Clean the query string

        try {
            if (query.equals("GET_ALL_STORES")) {
                // Return all stores as maps
                synchronized (storeLock) {
                    List<Map<String, Object>> storesList = new ArrayList<>();
                    for (models.Store store : storeMemory.values()) {
                        // Pass manager flag to include/exclude inactive products
                        // For GET_ALL_STORES (typically client search), we don't include inactive products
                        storesList.add(convertStoreToMap(store, false)); 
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
                    // Pass manager flag to include/exclude inactive products
                    Map<String, Object> storeMap = convertStoreToMap(store, isManagerQuery);
                    // Products are now added within convertStoreToMap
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
     * Includes calculated price category.
     */
    private Map<String, Object> convertStoreToMap(models.Store store, boolean includeInactiveProducts) {
        Map<String, Object> storeMap = new HashMap<>();
        storeMap.put("storeName", store.getStoreName());
        storeMap.put("latitude", store.getLatitude());
        storeMap.put("longitude", store.getLongitude());
        storeMap.put("foodCategory", store.getFoodCategory());
        storeMap.put("stars", store.getStars());
        storeMap.put("noOfVotes", store.getNoOfVotes());
        storeMap.put("storeLogo", store.getStoreLogo());
        storeMap.put("totalRevenue", store.getTotalRevenue());

        // Calculate and add price category dynamically
        storeMap.put("priceCategory", calculatePriceCategory(store.getStoreName()));

        // Add products separately, filtering based on flag
        List<Map<String, Object>> productsList = new ArrayList<>();
        synchronized (productLock) {
            List<models.Product> products = productMemory.getOrDefault(store.getStoreName(), new ArrayList<>());
            for (models.Product product : products) {
                if (includeInactiveProducts || product.isActive()) {
                    productsList.add(convertProductToMap(product));
                }
            }
        }
        storeMap.put("products", productsList);

        return storeMap;
    }

    // Overload for backward compatibility or simple cases (defaults to client view - active products only)
    private Map<String, Object> convertStoreToMap(models.Store store) {
        return convertStoreToMap(store, false); // Default: don't include inactive products
    }

    /**
     * Calculates the price category for a given store based on the average price of its active products.
     */
    private PriceCategory calculatePriceCategory(String storeName) {
        synchronized (productLock) {
            List<models.Product> products = productMemory.getOrDefault(storeName, new ArrayList<>());
            double sum = 0;
            int count = 0;
            for (models.Product p : products) {
                // Only consider active products for price category calculation
                if (p.isActive()) {
                    sum += p.getPrice();
                    count++;
                }
            }

            if (count == 0) {
                return PriceCategory.$;  // Default or handle as appropriate if no active products
            }

            double averagePrice = sum / count;
            if (averagePrice <= 5.0) {
                return PriceCategory.$;
            } else if (averagePrice <= 15.0) {
                return PriceCategory.$$;
            } else {
                return PriceCategory.$$$;
            }
        }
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
        productMap.put("isActive", product.isActive());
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

        return orderMap;
    }

    /**
     * Executes a map task as part of a MapReduce operation
     */
    private Object executeMapTask(mapreduce.MapTask mapTask) {
        MapContext context = new MapContext();
        try {
            // Prepare input data from local memory
            Map<String, List<String>> localInputData = new HashMap<>();
            synchronized (storeLock) {
                for (Map.Entry<String, models.Store> entry : storeMemory.entrySet()) {
                    // Serialize the Store object to JSON String
                    // Assuming a utility method serializeStoreToJson exists or we implement it
                    String storeJson = serializeStoreToJson(entry.getValue());
                    localInputData.put(entry.getKey(), Collections.singletonList(storeJson));
                }
            }

            // Execute the map function using the mapper from the task
            // and the prepared local data
            Mapper mapper = mapTask.getMapper();
            for (Map.Entry<String, List<String>> entry : localInputData.entrySet()) {
                mapper.map(entry.getKey(), entry.getValue(), context);
            }

            // Return success response with the intermediate data from the context
            return new protocol.Response("OK",
                    "Map task completed: " + mapTask.getTaskId(),
                    context.getIntermediateData());
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR",
                    "Map task execution failed: " + e.getMessage(),
                    null);
        }
    }

    // Helper method to serialize Store to JSON (implementation needed or reuse existing)
    private String serializeStoreToJson(models.Store store) {
        // Example implementation (adapt as needed, e.g., using org.json or Gson)
        // This is similar to the one in StoreFilterMapper, consider placing in a shared utility class
        try {
            org.json.JSONObject storeJson = new org.json.JSONObject();
            storeJson.put("storeName", store.getStoreName());
            storeJson.put("latitude", store.getLatitude());
            storeJson.put("longitude", store.getLongitude());
            storeJson.put("foodCategory", store.getFoodCategory());
            storeJson.put("stars", store.getStars());
            storeJson.put("noOfVotes", store.getNoOfVotes());
            storeJson.put("storeLogo", store.getStoreLogo());
            storeJson.put("totalRevenue", store.getTotalRevenue());
            storeJson.put("priceCategory", store.getPriceCategory());  // Include price category

            org.json.JSONArray productsArray = new org.json.JSONArray();
            List<models.Product> products = store.getProducts();
            if (products != null) {
                for (models.Product product : products) {
                    // Only include active products in the serialized version for filtering?
                    // Or rely on mapper/reducer to handle this? Let's include all for now.
                    org.json.JSONObject productJson = new org.json.JSONObject();
                    productJson.put("productName", product.getProductName());
                    productJson.put("type", product.getProductType()); // Make sure field name matches deserialization
                    productJson.put("availableAmount", product.getAvailableAmount());
                    productJson.put("price", product.getPrice());
                    productJson.put("isActive", product.isActive());
                    productsArray.put(productJson);
                }
            }
            storeJson.put("products", productsArray);

            return storeJson.toString();
        } catch (org.json.JSONException e) {
            System.err.println("Error serializing store to JSON: " + e.getMessage());
            return "{}"; // Return empty JSON object on error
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

                // Invalid data type if not models.Order
                return new protocol.Response("ERROR", "Invalid order data type, expected models.Order", null);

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
     * Performs product sales analysis on the provided data
     * This method calculates total sales for each product across all orders.
     */
    private protocol.Response productSalesAnalysis(Object data) {
        try {
            // Map to store total sales for each product category
            Map<String, Double> categorySales = new HashMap<>();
            // Map to store total quantity sold for each product category
            Map<String, Integer> categoryQuantities = new HashMap<>();
            // Map to quickly find product type by product name (needs pre-computation)
            Map<String, String> productTypeMap = new HashMap<>();

            // Pre-compute product name -> product type mapping for efficiency
            // Requires synchronizing on productLock
            synchronized(productLock) {
                for(List<models.Product> productList : productMemory.values()) {
                    for(models.Product product : productList) {
                        // Store the first encountered type if duplicates exist across stores (unlikely based on model)
                        productTypeMap.putIfAbsent(product.getProductName(), product.getProductType());
                    }
                }
            }


            synchronized (orderLock) {
                // Iterate over all orders in all stores
                for (List<models.Order> orderList : orderMemory.values()) {
                    for (models.Order order : orderList) {
                        // Process each order item
                        for (models.Order.OrderItem item : order.getItems()) {
                            String productName = item.getProductName();
                            // Look up the product type
                            String productType = productTypeMap.getOrDefault(productName, "Unknown"); // Default if product missing?

                            double itemTotal = item.getPrice() * item.getQuantity();
                            int itemQuantity = item.getQuantity();

                            // Update sales by category
                            categorySales.put(
                                productType,
                                categorySales.getOrDefault(productType, 0.0) + itemTotal
                            );

                            // Update quantities by category
                            categoryQuantities.put(
                                productType,
                                categoryQuantities.getOrDefault(productType, 0) + itemQuantity
                            );
                        }
                    }
                }
            }

            // Create result structure with sales data
            Map<String, Object> analysisResult = new HashMap<>();

            // Convert category sales to a list of maps for easier client-side handling
            List<Map<String, Object>> categoryDetails = new ArrayList<>();
            for (String productType : categorySales.keySet()) {
                Map<String, Object> categoryDetail = new HashMap<>();
                categoryDetail.put("productCategory", productType); // Use 'productCategory' key
                categoryDetail.put("totalSales", categorySales.get(productType));
                categoryDetail.put("quantitySold", categoryQuantities.get(productType));
                categoryDetails.add(categoryDetail);
            }

            // Sort by total sales (highest first)
            categoryDetails.sort((a, b) -> Double.compare((Double)b.get("totalSales"), (Double)a.get("totalSales")));

            // Add the sorted list to the result under a new key
            analysisResult.put("salesByCategory", categoryDetails); // Use 'salesByCategory' key

            // Add summary statistics (remains the same logic, but derived from category totals)
            double totalSales = categorySales.values().stream().mapToDouble(Double::doubleValue).sum();
            int totalItems = categoryQuantities.values().stream().mapToInt(Integer::intValue).sum();
            analysisResult.put("totalSales", totalSales);
            analysisResult.put("totalItemsSold", totalItems);
            analysisResult.put("categoryCount", categorySales.size()); // Count categories instead of products

            // Include timestamp of analysis
            analysisResult.put("analysisTimestamp", System.currentTimeMillis());

            return new protocol.Response("OK", "Sales analysis by category completed", analysisResult);
        } catch (Exception e) {
            e.printStackTrace();
            return new protocol.Response("ERROR", "Sales analysis by category failed: " + e.getMessage(), null);
        }
    }

    /**
     * Filters in‑memory stores by given criteria map.
     */
    private protocol.Response handleFilterStores(Map<String,Object> criteria) {
        List<Map<String,Object>> matches = new ArrayList<>();

        synchronized (storeLock) {
            for (models.Store store : storeMemory.values()) {
                if (matches(store, criteria)) {
                    Map<String,Object> m = new HashMap<>();
                    m.put("storeName", store.getStoreName());
                    m.put("foodCategory", store.getFoodCategory());
                    matches.add(m);
                }
            }
        }

        return new protocol.Response("OK", "Filtered stores", matches);
    }

    private boolean matches(models.Store store, Map<String,Object> criteria) {
        for (Map.Entry<String,Object> e : criteria.entrySet()) {
            String key = e.getKey();
            Object val = e.getValue();
            if ("storeName".equals(key)) {
                if (!store.getStoreName().equals(val)) return false;
            } else if ("foodCategory".equals(key)) {
                if (!store.getFoodCategory().equals(val)) return false;
            }
        }
        return true;
    }

    /**
     * Main entry point for running a worker server.
     */
    public static void main(String[] args) {
        try {
            Properties config = new Properties();
            try (InputStream input = 
                     WorkerServer.class.getClassLoader()
                                       .getResourceAsStream("config.properties")) {
                config.load(input);
            } catch (IOException e) {
                System.err.println("Unable to load configuration: " + e.getMessage());
            }

            int workerCount = Integer.parseInt(
                                  config.getProperty("worker.count", "5"));

            // Load all sample data once for the entire JVM
            loadSampleData();

            for (int i = 0; i < workerCount; i++) {
                final int workerId = i;
                new Thread(() -> {
                    try {
                        new WorkerServer(workerId).start();
                    } catch (Exception e) {
                        System.err.println("Error starting worker " 
                                           + workerId + ": " 
                                           + e.getMessage());
                    }
                }).start();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

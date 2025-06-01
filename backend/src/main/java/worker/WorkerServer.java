package worker;

import java.io.File;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import config.ConfigManager;
import enums.PriceCategory;
import mapreduce.MapContext;
import mapreduce.MapTask;
import models.Order;
import models.Product;
import models.Store;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;
import server.BaseServer;
import utils.DataLoader;
import utils.SalesCalculator;

/**
 * Refactored WorkerServer with reduced complexity.
 * Extends BaseServer to leverage common functionality.
 */
public class WorkerServer extends BaseServer {
    private static final Logger logger = Logger.getLogger(WorkerServer.class.getName());

    // In-memory data store (shared across all worker instances)
    private static final DataStore dataStore = new DataStore();
    private final int workerId;

    public WorkerServer() {
        this(0);
    }

    public WorkerServer(int workerId) {
        super("WorkerServer-" + workerId, calculateWorkerPort(workerId));
        this.workerId = workerId;

        // Load sample data on all workers (shared static dataStore)
        loadSampleData();
    }

    private static int calculateWorkerPort(int workerId) {
        ConfigManager config = ConfigManager.getInstance();
        return config.getWorkerPort(workerId);
    }

    @Override
    protected int getServerPort(int defaultPort) {
        // The correct port is already calculated in the constructor
        return defaultPort;
    }

    @Override
    protected void handleConnection(Socket clientSocket) {
        new WorkerTask(clientSocket).run();
    }

    /**
     * Load sample data into memory.
     */
    private static synchronized void loadSampleData() {
        if (!dataStore.isEmpty()) {
            return;  // Already loaded
        }

        try {
            String sampleDataDir = System.getProperty("user.dir") + 
                                File.separator + "sample-data" + 
                                File.separator + "stores";

            List<Store> stores = DataLoader.loadStoresFromDirectory(sampleDataDir);

            for (Store store : stores) {
                dataStore.addStore(store);
                logger.info("Loaded store: " + store.getStoreName() + 
                           " with " + store.getProducts().size() + " products");
            }

            logger.info("Successfully loaded " + stores.size() + " stores");
        } catch (Exception e) {
            logger.severe("Error loading sample data: " + e.getMessage());
        }
    }

    /**
     * Inner class to handle worker tasks.
     */
    private class WorkerTask extends server.BaseConnectionHandler {

        public WorkerTask(Socket socket) {
            super(socket, WorkerServer.logger);
        }

        @Override
        protected Object processRequest(Object request) {
            if (!(request instanceof Request)) {
                return new Response("ERROR", "Invalid request format", null);
            }

            Request req = (Request) request;
            RequestType type = RequestType.fromString(req.getRequestType());

            if (type == null) {
                return new Response("ERROR", "Unknown request type: " + req.getRequestType(), null);
            }

            try {
                switch (type) {
                    case STORE_OPERATION:
                        return handleStoreOperation(req);
                    case PRODUCT_OPERATION:
                        return handleProductOperation(req);
                    case QUERY_OPERATION:
                        return handleQueryOperation(req);
                    case MAP_TASK:
                        return handleMapTask(req);
                    case ORDER_PROCESSING:
                        return handleOrderProcessing(req);
                    case FILTER_STORES:
                        return handleFilterStores(req);
                    case PRODUCT_SALES_ANALYSIS:
                        return handleProductSalesAnalysis(req);
                    case AGGREGATE_SALES_PRODUCT:
                    case AGGREGATE_SALES_STORE:
                        return handleAggregateQuery(req);
                    case HEALTH_CHECK:
                        return new Response("OK", "Worker " + workerId + " is healthy", null);
                    case STATUS:
                        return getWorkerStatus();
                    default:
                        return new Response("ERROR", "Unsupported operation: " + type, null);
                }
            } catch (Exception e) {
                logger.severe("Error processing request: " + e.getMessage());
                return new Response("ERROR", "Internal error: " + e.getMessage(), null);
            }
        }

        @SuppressWarnings("unchecked")
        private Response handleStoreOperation(Request req) {
            Map<String, Object> data = (Map<String, Object>) req.getData();
            String operation = (String) data.get("operation");
            String storeName = (String) data.get("storeName");

            if (operation == null || storeName == null) {
                return new Response("ERROR", "Missing required fields", null);
            }

            switch (operation.toUpperCase()) {
                case "ADD":
                    Store store = (Store) data.get("store");
                    if (store == null) {
                        return new Response("ERROR", "Missing store object", null);
                    }
                    return dataStore.addStore(store) 
                        ? new Response("OK", "Store added", null)
                        : new Response("ERROR", "Store already exists", null);

                case "UPDATE":
                    Store updatedStore = (Store) data.get("store");
                    if (updatedStore == null) {
                        return new Response("ERROR", "Missing store object for update", null);
                    }

                    // Convert Store object to field updates map
                    Map<String, Object> updates = new HashMap<>();
                    updates.put("storeName", updatedStore.getStoreName());
                    updates.put("latitude", updatedStore.getLatitude());
                    updates.put("longitude", updatedStore.getLongitude());
                    updates.put("foodCategory", updatedStore.getFoodCategory());
                    updates.put("stars", updatedStore.getStars());
                    updates.put("noOfVotes", updatedStore.getNoOfVotes());
                    updates.put("storeLogo", updatedStore.getStoreLogo());
                    updates.put("products", updatedStore.getProducts());
                    updates.put("totalRevenue", updatedStore.getTotalRevenue());
                    updates.put("priceCategory", updatedStore.getPriceCategory() != null 
                        ? updatedStore.getPriceCategory().toString() : null);

                    return dataStore.updateStore(storeName, updates)
                        ? new Response("OK", "Store updated", null)
                        : new Response("ERROR", "Store not found", null);

                case "DELETE":
                    return dataStore.deleteStore(storeName)
                        ? new Response("OK", "Store deleted", null)
                        : new Response("ERROR", "Store not found", null);

                default:
                    return new Response("ERROR", "Unknown operation: " + operation, null);
            }
        }

        @SuppressWarnings("unchecked")
        private Response handleProductOperation(Request req) {
            Map<String, Object> data = (Map<String, Object>) req.getData();
            String operation = (String) data.get("operation");
            String storeName = (String) data.get("storeName");
            String productName = (String) data.get("productName");

            if (operation == null || storeName == null) {
                return new Response("ERROR", "Missing required fields", null);
            }

            switch (operation.toUpperCase()) {
                case "ADD":
                    if (productName == null) {
                        return new Response("ERROR", "Missing product name for ADD operation", null);
                    }

                    // Extract product details
                    String productType = (String) data.get("productType");
                    Integer availableAmount = ((Number) data.get("availableAmount")).intValue();
                    Double price = ((Number) data.get("price")).doubleValue();

                    if (productType == null || availableAmount == null || price == null) {
                        return new Response("ERROR", "Missing product details for ADD operation", null);
                    }

                    return dataStore.addProduct(storeName, productName, productType, availableAmount, price)
                        ? new Response("OK", "Product added successfully", null)
                        : new Response("ERROR", "Failed to add product (store not found or product already exists)", null);

                case "UPDATE":
                    if (productName == null) {
                        return new Response("ERROR", "Missing product name for UPDATE operation", null);
                    }

                    Integer newAmount = data.containsKey("availableAmount") ? 
                        ((Number) data.get("availableAmount")).intValue() : null;
                    Double newPrice = data.containsKey("price") ? 
                        ((Number) data.get("price")).doubleValue() : null;
                    String newType = (String) data.get("productType");

                    return dataStore.updateProduct(storeName, productName, newType, newAmount, newPrice)
                        ? new Response("OK", "Product updated successfully", null)
                        : new Response("ERROR", "Failed to update product (store or product not found)", null);

                case "REMOVE":
                    if (productName == null) {
                        return new Response("ERROR", "Missing product name for REMOVE operation", null);
                    }

                    return dataStore.removeProduct(storeName, productName)
                        ? new Response("OK", "Product removed successfully", null)
                        : new Response("ERROR", "Failed to remove product (store or product not found)", null);

                default:
                    return new Response("ERROR", "Unknown product operation: " + operation, null);
            }
        }

        private Response handleQueryOperation(Request req) {
            Object data = req.getData();

            if (data instanceof String) {
                String query = (String) data;
                if ("GET_ALL_STORES".equals(query)) {
                    return new Response("OK", "Stores retrieved", dataStore.getAllStores());
                } else if (query.startsWith("GET_STORE_")) {
                    String storeName = query.substring("GET_STORE_".length());
                    Map<String, Object> store = dataStore.getStore(storeName);
                    if (store != null) {
                        return new Response("OK", "Store retrieved", store);
                    } else {
                        return new Response("ERROR", "Store not found: " + storeName, null);
                    }
                }
            }

            return new Response("ERROR", "Invalid query", null);
        }

        @SuppressWarnings("unchecked")
        private Response handleMapTask(Request req) {
            if (!(req.getData() instanceof MapTask)) {
                return new Response("ERROR", "Invalid map task", null);
            }

            MapTask task = (MapTask) req.getData();
            Map<String, List<String>> result = new HashMap<>();

            try {
                // Execute map function on local data
                MapContext context = new MapContext();

                // Convert stores to JSON format for mapper
                Map<String, List<String>> storeData = new HashMap<>();
                for (Store store : dataStore.getAllStoresRaw()) {
                    // Serialize store to JSON representation
                    String storeJson = serializeStoreToJson(store);
                    List<String> storeInfo = new ArrayList<>();
                    storeInfo.add(storeJson);
                    storeData.put(store.getStoreName(), storeInfo);
                }

                // Execute mapper on each store
                for (Map.Entry<String, List<String>> entry : storeData.entrySet()) {
                    task.getMapper().map(entry.getKey(), entry.getValue(), context);
                }

                // Get results from context
                result = context.getIntermediateData();

                return new Response("OK", "Map task completed", result);
            } catch (Exception e) {
                logger.severe("Map task failed: " + e.getMessage());
                return new Response("ERROR", "Map task failed: " + e.getMessage(), null);
            }
        }

        private Response handleOrderProcessing(Request req) {
            Object data = req.getData();

            logger.info("Received ORDER_PROCESSING request. Data type: " + 
                       (data != null ? data.getClass().getName() : "null") + 
                       ", Data: " + data);

            if (!(data instanceof models.Order)) {
                logger.severe("Invalid order data type received. Expected models.Order but got: " + 
                             (data != null ? data.getClass().getName() : "null"));
                return new Response("ERROR", "Invalid order data type, expected models.Order but got " + 
                                   (data != null ? data.getClass().getName() : "null"), null);
            }

            models.Order order = (models.Order) data;
            String storeId = order.getStoreId();

            // Process the order
            String result = dataStore.processOrder(order);

            if (result == null) {
                // Order processed successfully
                logger.info("New order placed: " + order.getOrderId() + " for store: " + storeId);
                return new Response("OK", "Order processed successfully", order.getOrderId());
            } else {
                // Order failed
                return new Response("ERROR", result, null);
            }
        }

        @SuppressWarnings("unchecked")
        private Response handleFilterStores(Request req) {
            Map<String, Object> criteria = (Map<String, Object>) req.getData();
            List<Map<String, Object>> filtered = dataStore.filterStoresMinimal(criteria);
            return new Response("OK", "Stores filtered", filtered);
        }

        private Response handleAggregateQuery(Request req) {
            // Simplified aggregation
            Map<String, Object> result = new HashMap<>();
            result.put("total", dataStore.getAllStores().size());
            return new Response("OK", "Aggregation complete", result);
        }

        private Response getWorkerStatus() {
            Map<String, Object> status = new HashMap<>();
            status.put("workerId", workerId);
            status.put("port", port);
            status.put("storeCount", dataStore.getStoreCount());
            status.put("activeConnections", ((java.util.concurrent.ThreadPoolExecutor)executor).getActiveCount());
            return new Response("OK", "Worker status", status);
        }

        /**
         * Handle product sales analysis requests.
         */
        private Response handleProductSalesAnalysis(Request req) {
            try {
                // Map to store total sales for each product category
                Map<String, Double> categorySales = new HashMap<>();
                // Map to store total quantity sold for each product category
                Map<String, Integer> categoryQuantities = new HashMap<>();
                // Map to quickly find product type by product name
                Map<String, String> productTypeMap = new HashMap<>();

                // Pre-compute product name -> product type mapping
                Collection<Store> allStores = dataStore.getAllStoresRaw();
                for (Store store : allStores) {
                    if (store.getProducts() != null) {
                        for (Product product : store.getProducts()) {
                            productTypeMap.putIfAbsent(product.getProductName(), product.getProductType());
                        }
                    }
                }

                // Process all orders to calculate sales by category
                List<Order> allOrders = dataStore.getAllOrders();
                for (Order order : allOrders) {
                    for (Order.OrderItem item : order.getItems()) {
                        String productName = item.getProductName();
                        String productType = productTypeMap.getOrDefault(productName, "Unknown");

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

                // Create result structure with sales data
                Map<String, Object> analysisResult = new HashMap<>();

                // Convert category sales to a list of maps for easier client-side handling
                List<Map<String, Object>> categoryDetails = new ArrayList<>();
                for (String productType : categorySales.keySet()) {
                    Map<String, Object> categoryDetail = new HashMap<>();
                    categoryDetail.put("productCategory", productType);
                    categoryDetail.put("totalSales", categorySales.get(productType));
                    categoryDetail.put("quantitySold", categoryQuantities.get(productType));
                    categoryDetails.add(categoryDetail);
                }

                // Sort by total sales (highest first)
                categoryDetails.sort((a, b) -> Double.compare((Double)b.get("totalSales"), (Double)a.get("totalSales")));

                // Add the sorted list to the result
                analysisResult.put("salesByCategory", categoryDetails);

                // Add summary statistics
                double totalSales = SalesCalculator.calculateTotalSales(categorySales);
                int totalItems = SalesCalculator.calculateTotalItems(categoryQuantities);
                analysisResult.put("totalSales", totalSales);
                analysisResult.put("totalItemsSold", totalItems);
                analysisResult.put("categoryCount", categorySales.size());

                // Include timestamp of analysis
                analysisResult.put("analysisTimestamp", System.currentTimeMillis());

                return new Response("OK", "Sales analysis by category completed", analysisResult);
            } catch (Exception e) {
                logger.severe("Product sales analysis failed: " + e.getMessage());
                return new Response("ERROR", "Sales analysis failed: " + e.getMessage(), null);
            }
        }

        /**
         * Serialize a Store object to JSON string format.
         */
        private String serializeStoreToJson(Store store) {
            try {
                StringBuilder json = new StringBuilder();
                json.append("{");
                json.append("\"storeName\":\"").append(escapeJson(store.getStoreName())).append("\",");
                json.append("\"latitude\":").append(store.getLatitude()).append(",");
                json.append("\"longitude\":").append(store.getLongitude()).append(",");
                json.append("\"foodCategory\":\"").append(escapeJson(store.getFoodCategory())).append("\",");
                json.append("\"stars\":").append(store.getStars()).append(",");
                json.append("\"noOfVotes\":").append(store.getNoOfVotes()).append(",");
                json.append("\"storeLogo\":\"").append(escapeJson(store.getStoreLogo())).append("\",");

                // Add products array
                json.append("\"products\":[");
                if (store.getProducts() != null) {
                    for (int i = 0; i < store.getProducts().size(); i++) {
                        if (i > 0) json.append(",");
                        models.Product product = store.getProducts().get(i);
                        json.append("{");
                        json.append("\"productName\":\"").append(escapeJson(product.getProductName())).append("\",");
                        json.append("\"productType\":\"").append(escapeJson(product.getProductType())).append("\",");
                        json.append("\"availableAmount\":").append(product.getAvailableAmount()).append(",");
                        json.append("\"price\":").append(product.getPrice());
                        json.append("}");
                    }
                }
                json.append("]");
                json.append(",");

                json.append("\"totalRevenue\":").append(store.getTotalRevenue()).append(",");
                // Calculate priceCategory dynamically
                PriceCategory priceCategory = dataStore.calculatePriceCategory(store.getStoreName());
                json.append("\"priceCategory\":\"").append(priceCategory.toString());
                json.append("\"}");

                return json.toString();
            } catch (Exception e) {
                logger.severe("Error serializing store to JSON: " + e.getMessage());
                return "{}";
            }
        }

        /**
         * Escape JSON special characters.
         */
        private String escapeJson(String str) {
            if (str == null) return "";
            return str.replace("\\", "\\\\")
                     .replace("\"", "\\\"")
                     .replace("\n", "\\n")
                     .replace("\r", "\\r")
                     .replace("\t", "\\t");
        }
    }

    public static void main(String[] args) {
        try {
            int workerId = 0;
            int workerCount = 1;

            // Parse command line arguments
            if (args.length > 0) {
                workerId = Integer.parseInt(args[0]);
            }
            if (args.length > 1) {
                workerCount = Integer.parseInt(args[1]);
            }

            // Start single or multiple workers
            if (workerCount > 1) {
                // Start multiple workers in threads
                for (int i = 0; i < workerCount; i++) {
                    final int id = workerId + i;
                    new Thread(() -> new WorkerServer(id).start(), 
                              "WorkerServer-" + id).start();
                }

                // Keep main thread alive
                Thread.currentThread().join();
            } else {
                // Start single worker
                new WorkerServer(workerId).start();
            }
        } catch (Exception e) {
            logger.severe("Failed to start Worker server: " + e.getMessage());
            System.exit(1);
        }
    }
}

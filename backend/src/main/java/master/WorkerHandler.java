package master;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

import config.ConfigManager;
import connection.ConnectionPool;
import connection.PooledConnection;
import mapreduce.MapTask;
import mapreduce.Mapper;
import mapreduce.ReduceTask;
import mapreduce.Reducer;
import mapreduce.StoreFilterMapper;
import mapreduce.StoreFilterReducer;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;
import utils.SalesCalculator;

/**
 * Refactored WorkerHandler with simplified connection management and reduced complexity.
 * Uses connection pooling and better error handling.
 */
public class WorkerHandler {
    private static final Logger logger = Logger.getLogger(WorkerHandler.class.getName());

    private final ConfigManager config;
    private final ConnectionPool connectionPool;
    private final ReducerHandler reducerHandler;
    private final ExecutorService executor;
    private final int workerCount;
    private volatile boolean shutdown = false;

    private final ReplicaManager replicaManager;
    private final ReplicationCoordinator replicationCoordinator;

    public WorkerHandler(ConnectionPool connectionPool) {
        this.config = ConfigManager.getInstance();
        this.connectionPool = connectionPool;
        this.reducerHandler = new ReducerHandler(connectionPool);
        this.workerCount = config.getWorkerCount();
        this.executor = Executors.newCachedThreadPool();
        this.replicaManager = null;
        this.replicationCoordinator = null;
    }

    public WorkerHandler(ConnectionPool connectionPool, ReplicaManager replicaManager, ReplicationCoordinator replicationCoordinator) {
        this.config = ConfigManager.getInstance();
        this.connectionPool = connectionPool;
        this.reducerHandler = new ReducerHandler(connectionPool);
        this.workerCount = config.getWorkerCount();
        this.executor = Executors.newCachedThreadPool();
        this.replicaManager = replicaManager;
        this.replicationCoordinator = replicationCoordinator;
    }

    /**
     * Process a request by routing it to an appropriate worker.
     */
    public Object processRequest(Object request) {
        if (shutdown) {
            return new Response("ERROR", "Worker handler is shutting down", null);
        }

        if (!(request instanceof Request)) {
            return new Response("ERROR", "Invalid request format", null);
        }

        Request req = (Request) request;

        // Use active replication for write operations if replication is enabled
        if (replicaManager != null && replicationCoordinator != null) {
            return processRequestWithReplication(req);
        } else {
            // Fallback to original single-worker routing
            return processRequestSingleWorker(req);
        }
    }

    /**
     * Process request with active replication for write operations.
     */
    private Object processRequestWithReplication(Request req) {
        RequestType type = RequestType.fromString(req.getRequestType());

        if (type == null) {
            return new Response("ERROR", "Unknown request type: " + req.getRequestType(), null);
        }

        switch (type) {
            case STORE_OPERATION:
                return handleStoreOperationWithReplication(req);
            case PRODUCT_OPERATION:
                return handleProductOperationWithReplication(req);
            case ORDER_PROCESSING:
                return handleOrderProcessingWithReplication(req);
            default:
                // For read operations, route to primary replica
                return processRequestSingleWorker(req);
        }
    }

    /**
     * Handle store operation with replication.
     */
    @SuppressWarnings("unchecked")
    private Object handleStoreOperationWithReplication(Request req) {
        try {
            Map<String, Object> data = (Map<String, Object>) req.getData();
            String operation = (String) data.get("operation");
            String storeName = (String) data.get("storeName");
            String storeData = (String) data.get("storeData");

            if (storeName == null) {
                return new Response("ERROR", "Store name is required", null);
            }

            // For ADD operations, assign replicas first
            if ("ADD".equals(operation)) {
                replicaManager.assignReplicas(storeName);
            }

            // For DELETE operations, use broadcast (existing behavior)
            if ("DELETE".equals(operation)) {
                replicaManager.removeStore(storeName);
                return handleAggregateQuery(req);
            }

            // Replicate to all replicas
            boolean success = replicationCoordinator.replicateStoreOperation(operation, storeName, storeData);

            if (success) {
                return new Response("OK", "Store operation replicated successfully", null);
            } else {
                return new Response("ERROR", "Failed to replicate store operation", null);
            }

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error handling store operation with replication", e);
            return new Response("ERROR", "Failed to process store operation: " + e.getMessage(), null);
        }
    }

    /**
     * Handle product operation with replication.
     */
    @SuppressWarnings("unchecked")
    private Object handleProductOperationWithReplication(Request req) {
        try {
            Map<String, Object> data = (Map<String, Object>) req.getData();
            String operation = (String) data.get("operation");
            String storeName = (String) data.get("storeName");
            String productData = (String) data.get("productData");

            if (storeName == null) {
                return new Response("ERROR", "Store name is required", null);
            }

            // Ensure store has replicas assigned
            replicaManager.assignReplicas(storeName);

            // Replicate to all replicas
            boolean success = replicationCoordinator.replicateProductOperation(operation, storeName, productData);

            if (success) {
                return new Response("OK", "Product operation replicated successfully", null);
            } else {
                return new Response("ERROR", "Failed to replicate product operation", null);
            }

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error handling product operation with replication", e);
            return new Response("ERROR", "Failed to process product operation: " + e.getMessage(), null);
        }
    }

    /**
     * Handle order processing with replication.
     */
    private Object handleOrderProcessingWithReplication(Request req) {
        try {
            // Extract store name from order data
            String storeName = extractStoreNameFromOrder(req.getData());

            if (storeName == null) {
                return new Response("ERROR", "Store name is required for order processing", null);
            }

            // Ensure store has replicas assigned
            replicaManager.assignReplicas(storeName);

            // Replicate to all replicas
            boolean success = replicationCoordinator.replicateOrderProcessing(storeName, req.getData());

            if (success) {
                // Extract order ID from the order data for the response
                String orderId = null;
                try {
                    if (req.getData() instanceof models.Order) {
                        models.Order order = (models.Order) req.getData();
                        orderId = order.getOrderId();
                    }
                } catch (Exception e) {
                    logger.warning("Could not extract order ID from request data: " + e.getMessage());
                }
                
                return new Response("OK", "Order processing replicated successfully", orderId);
            } else {
                return new Response("ERROR", "Failed to replicate order processing", null);
            }

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error handling order processing with replication", e);
            return new Response("ERROR", "Failed to process order: " + e.getMessage(), null);
        }
    }

    /**
     * Extract store name from order data.
     */
    private String extractStoreNameFromOrder(Object data) {
        if (data instanceof models.Order) {
            return ((models.Order) data).getStoreId();
        }
        // Handle other order data formats if needed
        return null;
    }

    /**
     * Process request with single worker (original behavior).
     */
    private Object processRequestSingleWorker(Request req) {
        // For read operations with replication, route to primary replica
        if (replicaManager != null) {
            String storeName = extractStoreNameFromRequest(req);
            if (storeName != null) {
                Integer primaryWorker = replicaManager.getPrimaryWorker(storeName);
                if (primaryWorker != null) {
                    try {
                        return sendToWorker(primaryWorker, req);
                    } catch (Exception e) {
                        logger.log(Level.WARNING, "Primary worker " + primaryWorker + " failed, trying other replicas", e);
                        // Try other replicas
                        List<Integer> replicas = replicaManager.getHealthyReplicas(storeName);
                        for (Integer workerId : replicas) {
                            if (!workerId.equals(primaryWorker)) {
                                try {
                                    return sendToWorker(workerId, req);
                                } catch (Exception e2) {
                                    logger.log(Level.WARNING, "Replica worker " + workerId + " failed", e2);
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fallback to original consistent hashing
        int workerId = selectWorker(req);

        try {
            return sendToWorker(workerId, req);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to process request on worker " + workerId, e);
            // Try another worker
            for (int i = 0; i < workerCount; i++) {
                if (i != workerId) {
                    try {
                        return sendToWorker(i, req);
                    } catch (Exception e2) {
                        logger.log(Level.WARNING, "Failed to process request on worker " + i, e2);
                    }
                }
            }
            return new Response("ERROR", "All workers failed: " + e.getMessage(), null);
        }
    }

    /**
     * Extract store name from request for routing.
     */
    private String extractStoreNameFromRequest(Request req) {
        RequestType type = RequestType.fromString(req.getRequestType());
        Object data = req.getData();

        if (type == null) return null;

        switch (type) {
            case STORE_OPERATION:
            case PRODUCT_OPERATION:
                if (data instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) data;
                    Object storeName = map.get("storeName");
                    if (storeName != null) return storeName.toString();
                    Object storeId = map.get("storeId");
                    if (storeId != null) return storeId.toString();
                }
                break;
            case ORDER_PROCESSING:
                return extractStoreNameFromOrder(data);
            case QUERY_OPERATION:
                if (data instanceof String) {
                    String query = (String) data;
                    if (query.startsWith("GET_STORE_")) {
                        return query.substring("GET_STORE_".length());
                    }
                }
                if (data instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) data;
                    Object storeName = map.get("storeName");
                    if (storeName != null) return storeName.toString();
                    Object storeId = map.get("storeId");
                    if (storeId != null) return storeId.toString();
                }
                break;
        }

        return null;
    }

    /**
     * Send request to specific worker.
     */
    private Object sendToWorker(int workerId, Object request) throws Exception {
        String host = config.getWorkerHost(workerId);
        int port = config.getWorkerPort(workerId);

        try (PooledConnection conn = connectionPool.getConnection(host, port)) {
            return conn.sendRequest(request);
        }
    }

    /**
     * Select worker based on request type and data.
     */
    private int selectWorker(Request request) {
        if (workerCount == 0) return 0;

        RequestType type = RequestType.fromString(request.getRequestType());
        Object data = request.getData();

        // Use consistent hashing for data affinity
        String key = extractKey(type, data);
        return Math.abs(key.hashCode() % workerCount);
    }

    /**
     * Extract key for consistent hashing.
     */
    private String extractKey(RequestType type, Object data) {
        if (type == null) return "default";
        
        switch (type) {
            case STORE_OPERATION:
            case PRODUCT_OPERATION:
                if (data instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) data;
                    Object storeName = map.get("storeName");
                    if (storeName != null) return storeName.toString();
                    Object storeId = map.get("storeId");
                    if (storeId != null) return storeId.toString();
                }
                break;
            case ORDER_PROCESSING:
                if (data instanceof models.Order) {
                    models.Order order = (models.Order) data;
                    return order.getStoreId();
                }
                break;
            case QUERY_OPERATION:
                if (data instanceof String) {
                    String query = (String) data;
                    if (query.startsWith("GET_STORE_")) {
                        // Extract store name from GET_STORE_StoreName
                        return query.substring("GET_STORE_".length());
                    }
                }
                if (data instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) data;
                    Object storeName = map.get("storeName");
                    if (storeName != null) return storeName.toString();
                    Object storeId = map.get("storeId");
                    if (storeId != null) return storeId.toString();
                }
                break;
            case MAP_TASK:
                if (data instanceof MapTask) {
                    return ((MapTask) data).getTaskId();
                }
                break;
            case REDUCE_TASK:
                if (data instanceof ReduceTask) {
                    return ((ReduceTask) data).getTaskId();
                }
                break;
        }

        return type.toString();
    }

    /**
     * Handle filter stores request using MapReduce.
     */
    @SuppressWarnings("unchecked")
    public Response handleFilterStores(Request request) {
        if (!(request.getData() instanceof Map)) {
            return new Response("ERROR", "Invalid filter criteria", null);
        }

        Map<String, Object> criteria = (Map<String, Object>) request.getData();

        try {
            // Execute distributed MapReduce
            Mapper mapper = new StoreFilterMapper(criteria);
            Reducer reducer = new StoreFilterReducer();

            Map<String, List<String>> result = executeDistributedMapReduce(mapper, reducer);

            // Convert results to list of stores
            List<Map<String, Object>> stores = new ArrayList<>();
            if (result.containsKey("filtered_stores")) {
                for (String storeJson : result.get("filtered_stores")) {
                    stores.add(parseStoreJson(storeJson));
                }
            }

            return new Response("OK", "Filtered stores retrieved", stores);
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error executing filter stores", e);
            return new Response("ERROR", "Failed to filter stores: " + e.getMessage(), null);
        }
    }

    /**
     * Handle aggregate query by broadcasting to all workers.
     */
    public Response handleAggregateQuery(Request request) {
        List<Future<Response>> futures = new ArrayList<>();

        // Send to all workers in parallel
        for (int i = 0; i < workerCount; i++) {
            final int workerId = i;
            Future<Response> future = executor.submit(() -> {
                try {
                    Object result = sendToWorker(workerId, request);
                    if (result instanceof Response) {
                        return (Response) result;
                    }
                    return new Response("ERROR", "Invalid response from worker", null);
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Worker " + workerId + " failed", e);
                    return new Response("ERROR", "Worker failed: " + e.getMessage(), null);
                }
            });
            futures.add(future);
        }

        // Collect and aggregate results
        Object aggregatedResult = null;
        int successCount = 0;

        // Check if this is a GET_ALL_STORES query
        boolean isGetAllStores = request.getData() instanceof String && "GET_ALL_STORES".equals(request.getData());

        // Check if this is a DELETE store operation
        boolean isDeleteStore = false;
        if (request.getData() instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) request.getData();
            isDeleteStore = "DELETE".equals(data.get("operation"));
        }

        // Check if this is a PRODUCT_SALES_ANALYSIS request
        boolean isProductSalesAnalysis = "PRODUCT_SALES_ANALYSIS".equals(request.getRequestType());

        if (isGetAllStores) {
            // For GET_ALL_STORES, aggregate lists of stores
            List<Map<String, Object>> allStores = new ArrayList<>();
            for (Future<Response> future : futures) {
                try {
                    Response resp = future.get(config.getConnectionTimeout(), TimeUnit.MILLISECONDS);
                    if ("OK".equals(resp.getStatus()) && resp.getData() instanceof List) {
                        successCount++;
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> stores = (List<Map<String, Object>>) resp.getData();
                        allStores.addAll(stores);
                    }
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Failed to get result from worker", e);
                }
            }
            aggregatedResult = allStores;
        } else if (isDeleteStore) {
            // For DELETE operations, just check if at least one worker succeeded
            for (Future<Response> future : futures) {
                try {
                    Response resp = future.get(config.getConnectionTimeout(), TimeUnit.MILLISECONDS);
                    if ("OK".equals(resp.getStatus())) {
                        successCount++;
                    }
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Failed to get result from worker", e);
                }
            }
            // Return a simple success response for DELETE operations
            aggregatedResult = null;
        } else if (isProductSalesAnalysis) {
            // For PRODUCT_SALES_ANALYSIS, aggregate sales data specially
            aggregatedResult = aggregateSalesData(futures);
            successCount = aggregatedResult != null ? 1 : 0;
        } else {
            // For other aggregate queries (sales, etc.), aggregate maps
            Map<String, Object> aggregated = new HashMap<>();
            for (Future<Response> future : futures) {
                try {
                    Response resp = future.get(config.getConnectionTimeout(), TimeUnit.MILLISECONDS);
                    if ("OK".equals(resp.getStatus()) && resp.getData() instanceof Map) {
                        successCount++;
                        aggregateData(aggregated, (Map<String, Object>) resp.getData());
                    }
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Failed to get result from worker", e);
                }
            }
            aggregatedResult = aggregated;
        }

        if (successCount == 0) {
            return new Response("ERROR", "All workers failed", null);
        }

        String message;
        if (isGetAllStores) {
            message = "Stores retrieved";
        } else if (isDeleteStore) {
            message = "Store deleted";
        } else if (isProductSalesAnalysis) {
            message = "Sales analysis by category completed";
        } else {
            message = "Aggregation complete";
        }
        return new Response("OK", message, aggregatedResult);
    }

    /**
     * Execute distributed MapReduce job.
     */
    private Map<String, List<String>> executeDistributedMapReduce(Mapper mapper, Reducer reducer) throws Exception {
        // Map phase - send to all workers
        List<Future<Map<String, List<String>>>> mapFutures = new ArrayList<>();

        for (int i = 0; i < workerCount; i++) {
            final int workerId = i;
            Future<Map<String, List<String>>> future = executor.submit(() -> {
                try {
                    MapTask task = new MapTask("map-" + System.nanoTime() + "-w" + workerId, new HashMap<>(), mapper);
                    Request mapRequest = new Request(RequestType.MAP_TASK.getValue(), task);

                    Object result = sendToWorker(workerId, mapRequest);
                    if (result instanceof Response) {
                        Response resp = (Response) result;
                        if ("OK".equals(resp.getStatus()) && resp.getData() instanceof Map) {
                            return (Map<String, List<String>>) resp.getData();
                        }
                    }
                    throw new RuntimeException("Invalid map response from worker " + workerId);
                } catch (Exception e) {
                    logger.log(Level.SEVERE, "Map task failed on worker " + workerId, e);
                    throw new RuntimeException("Map failed", e);
                }
            });
            mapFutures.add(future);
        }

        // Collect map results
        Map<String, List<String>> allMapOutputs = new HashMap<>();
        for (Future<Map<String, List<String>>> future : mapFutures) {
            try {
                Map<String, List<String>> mapOutput = future.get(config.getConnectionTimeout(), TimeUnit.MILLISECONDS);
                mapOutput.forEach((key, values) -> 
                    allMapOutputs.computeIfAbsent(key, k -> new ArrayList<>()).addAll(values)
                );
            } catch (Exception e) {
                throw new RuntimeException("Failed to collect map results", e);
            }
        }

        // Reduce phase - send to reducer
        return reducerHandler.executeReduceTask("reduce-" + System.nanoTime(), allMapOutputs, reducer);
    }

    /**
     * Aggregate data from multiple workers.
     */
    private void aggregateData(Map<String, Object> target, Map<String, Object> source) {
        source.forEach((key, value) -> {
            if (value instanceof Number) {
                Number existing = (Number) target.getOrDefault(key, 0.0);
                double sum = existing.doubleValue() + ((Number) value).doubleValue();
                target.put(key, sum);
            } else if (value instanceof Map) {
                Map<String, Object> targetMap = (Map<String, Object>) target.computeIfAbsent(key, k -> new HashMap<>());
                aggregateData(targetMap, (Map<String, Object>) value);
            }
        });
    }

    /**
     * Aggregate sales data from multiple workers for PRODUCT_SALES_ANALYSIS.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> aggregateSalesData(List<Future<Response>> futures) {
        Map<String, Double> categorySales = new HashMap<>();
        Map<String, Integer> categoryQuantities = new HashMap<>();

        for (Future<Response> future : futures) {
            try {
                Response resp = future.get(config.getConnectionTimeout(), TimeUnit.MILLISECONDS);
                if ("OK".equals(resp.getStatus()) && resp.getData() instanceof Map) {
                    Map<String, Object> workerData = (Map<String, Object>) resp.getData();

                    // Extract salesByCategory list from this worker
                    List<Map<String, Object>> salesByCategory = 
                        (List<Map<String, Object>>) workerData.get("salesByCategory");

                    if (salesByCategory != null) {
                        for (Map<String, Object> categoryData : salesByCategory) {
                            String productCategory = (String) categoryData.get("productCategory");
                            Double totalSales = ((Number) categoryData.get("totalSales")).doubleValue();
                            Integer quantitySold = ((Number) categoryData.get("quantitySold")).intValue();

                            // Aggregate by category
                            categorySales.put(productCategory, 
                                categorySales.getOrDefault(productCategory, 0.0) + totalSales);
                            categoryQuantities.put(productCategory, 
                                categoryQuantities.getOrDefault(productCategory, 0) + quantitySold);
                        }
                    }
                }
            } catch (Exception e) {
                logger.log(Level.WARNING, "Failed to aggregate sales data from worker", e);
            }
        }

        // Create aggregated result
        Map<String, Object> aggregatedResult = new HashMap<>();

        // Convert aggregated data back to the expected format
        List<Map<String, Object>> categoryDetails = new ArrayList<>();
        for (String productCategory : categorySales.keySet()) {
            Map<String, Object> categoryDetail = new HashMap<>();
            categoryDetail.put("productCategory", productCategory);
            categoryDetail.put("totalSales", categorySales.get(productCategory));
            categoryDetail.put("quantitySold", categoryQuantities.get(productCategory));
            categoryDetails.add(categoryDetail);
        }

        // Sort by total sales (highest first)
        categoryDetails.sort((a, b) -> Double.compare(
            ((Number) b.get("totalSales")).doubleValue(), 
            ((Number) a.get("totalSales")).doubleValue()));

        aggregatedResult.put("salesByCategory", categoryDetails);

        // Calculate summary statistics
        double totalSales = SalesCalculator.calculateTotalSales(categorySales);
        int totalItems = SalesCalculator.calculateTotalItems(categoryQuantities);
        aggregatedResult.put("totalSales", totalSales);
        aggregatedResult.put("totalItemsSold", totalItems);
        aggregatedResult.put("categoryCount", categorySales.size());
        aggregatedResult.put("analysisTimestamp", System.currentTimeMillis());

        return aggregatedResult;
    }

    /**
     * Parse store JSON string to Map.
     */
    private Map<String, Object> parseStoreJson(String jsonString) {
        try {
            JSONObject jsonObj = new JSONObject(jsonString);
            Map<String, Object> store = new HashMap<>();

            store.put("storeName", jsonObj.getString("storeName"));
            store.put("latitude", jsonObj.getDouble("latitude"));
            store.put("longitude", jsonObj.getDouble("longitude"));
            store.put("foodCategory", jsonObj.getString("foodCategory"));
            store.put("stars", jsonObj.getDouble("stars"));
            store.put("noOfVotes", jsonObj.getInt("noOfVotes"));
            store.put("storeLogo", jsonObj.getString("storeLogo"));

            if (jsonObj.has("products")) {
                JSONArray productsArray = jsonObj.getJSONArray("products");
                List<Map<String, Object>> products = new ArrayList<>();

                for (int i = 0; i < productsArray.length(); i++) {
                    JSONObject productJson = productsArray.getJSONObject(i);
                    Map<String, Object> product = new HashMap<>();

                    product.put("productName", productJson.getString("productName"));
                    product.put("productType", productJson.getString("productType"));
                    product.put("availableAmount", productJson.getInt("availableAmount"));
                    product.put("price", productJson.getDouble("price"));

                    products.add(product);
                }
                store.put("products", products);
            }

            store.put("totalRevenue", jsonObj.optDouble("totalRevenue", 0.0));
            if (jsonObj.has("priceCategory")) {
                store.put("priceCategory", jsonObj.getString("priceCategory"));
            }

            return store;
        } catch (org.json.JSONException e) {
            logger.log(Level.WARNING, "Failed to parse store JSON: " + jsonString, e);
            // Fallback to the original behavior to avoid breaking existing code
            Map<String, Object> store = new HashMap<>();
            store.put("error", "JSON parse error: " + e.getMessage());
            store.put("rawJson", jsonString);
            return store;
        }
    }

    /**
     * Convert store Map to JSON string
     */
    private String storeMapToJson(Map<String, Object> storeMap) {
        try {
            JSONObject jsonObj = new JSONObject();

            for (Map.Entry<String, Object> entry : storeMap.entrySet()) {
                jsonObj.put(entry.getKey(), entry.getValue());
            }

            return jsonObj.toString();

        } catch (JSONException e) {
            logger.log(Level.WARNING, "Failed to convert store map to JSON", e);
            return "{}";
        }
    }

    /**
     * Get count of active workers.
     */
    public int getActiveWorkerCount() {
        int active = 0;
        for (int i = 0; i < workerCount; i++) {
            try {
                String host = config.getWorkerHost(i);
                int port = config.getWorkerPort(i);
                try (PooledConnection conn = connectionPool.getConnection(host, port)) {
                    Request healthCheck = new Request(RequestType.HEALTH_CHECK.getValue(), null);
                    Object response = conn.sendRequest(healthCheck);
                    if (response instanceof Response && "OK".equals(((Response)response).getStatus())) {
                        active++;
                    }
                }
            } catch (Exception e) {
                // Worker not available
                logger.log(Level.WARNING, "Worker " + i + " is not active", e);
            }
        }
        return active;
    }

    /**
     * Shutdown the handler.
     */
    public void shutdown() {
        shutdown = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }

        if (reducerHandler != null) {
            reducerHandler.shutdown();
        }
    }
}

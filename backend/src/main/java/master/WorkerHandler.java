package master;

import config.ConfigManager;
import connection.ConnectionPool;
import connection.PooledConnection;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import mapreduce.*;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;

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
    
    public WorkerHandler(ConnectionPool connectionPool) {
        this.config = ConfigManager.getInstance();
        this.connectionPool = connectionPool;
        this.reducerHandler = new ReducerHandler(connectionPool);
        this.workerCount = config.getWorkerCount();
        this.executor = Executors.newCachedThreadPool();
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
        int workerId = selectWorker(req);
        
        try {
            return sendToWorker(workerId, request);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to process request on worker " + workerId, e);
            // Try another worker
            for (int i = 0; i < workerCount; i++) {
                if (i != workerId) {
                    try {
                        return sendToWorker(i, request);
                    } catch (Exception e2) {
                        logger.log(Level.WARNING, "Failed to process request on worker " + i, e2);
                    }
                }
            }
            return new Response("ERROR", "All workers failed: " + e.getMessage(), null);
        }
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
            case QUERY_OPERATION:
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
        Map<String, Object> aggregated = new HashMap<>();
        int successCount = 0;
        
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
        
        if (successCount == 0) {
            return new Response("ERROR", "All workers failed", null);
        }
        
        return new Response("OK", "Aggregation complete", aggregated);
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
     * Parse store JSON string to Map.
     */
    private Map<String, Object> parseStoreJson(String json) {
        // Simple JSON parsing - in production use proper JSON library
        Map<String, Object> store = new HashMap<>();
        // Implementation would parse JSON properly
        store.put("json", json);
        return store;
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
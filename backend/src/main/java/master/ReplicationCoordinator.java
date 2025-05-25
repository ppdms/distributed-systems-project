package master;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import config.ConfigManager;
import connection.ConnectionPool;
import connection.PooledConnection;
import protocol.Request;
import protocol.Response;

/**
 * ReplicationCoordinator handles synchronous replication operations.
 * Ensures that write operations are applied to all replicas atomically.
 */
public class ReplicationCoordinator {
    private static final Logger logger = Logger.getLogger(ReplicationCoordinator.class.getName());
    
    private final ConfigManager config;
    private final ReplicaManager replicaManager;
    private final ConnectionPool connectionPool;
    private final ExecutorService executorService;
    
    private static final int REPLICATION_TIMEOUT = 10; // seconds
    
    public ReplicationCoordinator(ReplicaManager replicaManager, ConnectionPool connectionPool) {
        this.config = ConfigManager.getInstance();
        this.replicaManager = replicaManager;
        this.connectionPool = connectionPool;
        this.executorService = Executors.newFixedThreadPool(config.getThreadPoolSize());
    }
    
    /**
     * Replicate a store operation (ADD/UPDATE) to all replicas.
     */
    public boolean replicateStoreOperation(String operation, String storeName, String storeData) {
        List<Integer> replicas = replicaManager.getHealthyReplicas(storeName);
        
        if (replicas.isEmpty()) {
            logger.severe("No healthy replicas available for store: " + storeName);
            return false;
        }
        
        logger.info("Replicating " + operation + " operation for store '" + storeName + 
                   "' to " + replicas.size() + " replicas: " + replicas);
        
        // Create futures for all replica operations
        CompletableFuture<Boolean>[] futures = new CompletableFuture[replicas.size()];
        
        for (int i = 0; i < replicas.size(); i++) {
            final int workerId = replicas.get(i);
            futures[i] = CompletableFuture.supplyAsync(() -> {
                return sendOperationToWorker(workerId, operation, storeName, storeData);
            }, executorService);
        }
        
        // Wait for all operations to complete
        try {
            CompletableFuture<Void> allOf = CompletableFuture.allOf(futures);
            allOf.get(REPLICATION_TIMEOUT, TimeUnit.SECONDS);
            
            // Check if all operations succeeded
            boolean allSucceeded = true;
            for (CompletableFuture<Boolean> future : futures) {
                if (!future.get()) {
                    allSucceeded = false;
                    break;
                }
            }
            
            if (allSucceeded) {
                logger.info("Successfully replicated " + operation + " for store: " + storeName);
                return true;
            } else {
                logger.warning("Some replicas failed for " + operation + " operation on store: " + storeName);
                // In a production system, you might want to implement compensation logic here
                return false;
            }
            
        } catch (Exception e) {
            logger.severe("Replication failed for store " + storeName + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Replicate a product operation to all replicas of the store.
     */
    public boolean replicateProductOperation(String operation, String storeName, String productData) {
        List<Integer> replicas = replicaManager.getHealthyReplicas(storeName);
        
        if (replicas.isEmpty()) {
            logger.severe("No healthy replicas available for store: " + storeName);
            return false;
        }
        
        logger.info("Replicating product " + operation + " for store '" + storeName + 
                   "' to " + replicas.size() + " replicas: " + replicas);
        
        // Create futures for all replica operations
        CompletableFuture<Boolean>[] futures = new CompletableFuture[replicas.size()];
        
        for (int i = 0; i < replicas.size(); i++) {
            final int workerId = replicas.get(i);
            futures[i] = CompletableFuture.supplyAsync(() -> {
                return sendProductOperationToWorker(workerId, operation, storeName, productData);
            }, executorService);
        }
        
        // Wait for all operations to complete
        try {
            CompletableFuture<Void> allOf = CompletableFuture.allOf(futures);
            allOf.get(REPLICATION_TIMEOUT, TimeUnit.SECONDS);
            
            // Check if all operations succeeded
            boolean allSucceeded = true;
            for (CompletableFuture<Boolean> future : futures) {
                if (!future.get()) {
                    allSucceeded = false;
                    break;
                }
            }
            
            if (allSucceeded) {
                logger.info("Successfully replicated product " + operation + " for store: " + storeName);
                return true;
            } else {
                logger.warning("Some replicas failed for product " + operation + " on store: " + storeName);
                return false;
            }
            
        } catch (Exception e) {
            logger.severe("Product replication failed for store " + storeName + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Replicate an order processing operation to all replicas.
     */
    public boolean replicateOrderProcessing(String storeName, String orderData) {
        List<Integer> replicas = replicaManager.getHealthyReplicas(storeName);
        
        if (replicas.isEmpty()) {
            logger.severe("No healthy replicas available for store: " + storeName);
            return false;
        }
        
        logger.info("Replicating order processing for store '" + storeName + 
                   "' to " + replicas.size() + " replicas: " + replicas);
        
        // Create futures for all replica operations
        CompletableFuture<Boolean>[] futures = new CompletableFuture[replicas.size()];
        
        for (int i = 0; i < replicas.size(); i++) {
            final int workerId = replicas.get(i);
            futures[i] = CompletableFuture.supplyAsync(() -> {
                return sendOrderProcessingToWorker(workerId, storeName, orderData);
            }, executorService);
        }
        
        // Wait for all operations to complete
        try {
            CompletableFuture<Void> allOf = CompletableFuture.allOf(futures);
            allOf.get(REPLICATION_TIMEOUT, TimeUnit.SECONDS);
            
            // Check if all operations succeeded
            boolean allSucceeded = true;
            for (CompletableFuture<Boolean> future : futures) {
                if (!future.get()) {
                    allSucceeded = false;
                    break;
                }
            }
            
            if (allSucceeded) {
                logger.info("Successfully replicated order processing for store: " + storeName);
                return true;
            } else {
                logger.warning("Some replicas failed for order processing on store: " + storeName);
                return false;
            }
            
        } catch (Exception e) {
            logger.severe("Order processing replication failed for store " + storeName + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Send a store operation to a specific worker.
     */
    private boolean sendOperationToWorker(int workerId, String operation, String storeName, String storeData) {
        try {
            String host = config.getWorkerHost(workerId);
            int port = config.getWorkerPort(workerId);
            
            // Create request object
            Request request = new Request("STORE_OPERATION", createStoreOperationData(operation, storeName, storeData));
            
            try (PooledConnection conn = connectionPool.getConnection(host, port)) {
                Object responseObj = conn.sendRequest(request);
                
                if (responseObj instanceof Response) {
                    Response response = (Response) responseObj;
                    boolean success = "OK".equals(response.getStatus());
                    
                    if (!success) {
                        logger.warning("Worker " + workerId + " failed " + operation + " for store " + storeName + 
                                      ": " + response.getMessage());
                        replicaManager.markWorkerUnhealthy(workerId);
                    }
                    
                    return success;
                } else {
                    logger.warning("Invalid response type from worker " + workerId);
                    replicaManager.markWorkerUnhealthy(workerId);
                    return false;
                }
            }
            
        } catch (Exception e) {
            logger.warning("Failed to send " + operation + " to worker " + workerId + ": " + e.getMessage());
            replicaManager.markWorkerUnhealthy(workerId);
            return false;
        }
    }
    
    /**
     * Send a product operation to a specific worker.
     */
    private boolean sendProductOperationToWorker(int workerId, String operation, String storeName, String productData) {
        try {
            String host = config.getWorkerHost(workerId);
            int port = config.getWorkerPort(workerId);
            
            // Create request object
            Request request = new Request("PRODUCT_OPERATION", createProductOperationData(operation, storeName, productData));
            
            try (PooledConnection conn = connectionPool.getConnection(host, port)) {
                Object responseObj = conn.sendRequest(request);
                
                if (responseObj instanceof Response) {
                    Response response = (Response) responseObj;
                    boolean success = "OK".equals(response.getStatus());
                    
                    if (!success) {
                        logger.warning("Worker " + workerId + " failed product " + operation + " for store " + storeName + 
                                      ": " + response.getMessage());
                        replicaManager.markWorkerUnhealthy(workerId);
                    }
                    
                    return success;
                } else {
                    logger.warning("Invalid response type from worker " + workerId);
                    replicaManager.markWorkerUnhealthy(workerId);
                    return false;
                }
            }
            
        } catch (Exception e) {
            logger.warning("Failed to send product " + operation + " to worker " + workerId + ": " + e.getMessage());
            replicaManager.markWorkerUnhealthy(workerId);
            return false;
        }
    }
    
    /**
     * Send order processing to a specific worker.
     */
    private boolean sendOrderProcessingToWorker(int workerId, String storeName, String orderData) {
        try {
            String host = config.getWorkerHost(workerId);
            int port = config.getWorkerPort(workerId);
            
            // Create request object - parse orderData as it might be a JSON string
            Request request = new Request("ORDER_PROCESSING", orderData);
            
            try (PooledConnection conn = connectionPool.getConnection(host, port)) {
                Object responseObj = conn.sendRequest(request);
                
                if (responseObj instanceof Response) {
                    Response response = (Response) responseObj;
                    boolean success = "OK".equals(response.getStatus());
                    
                    if (!success) {
                        logger.warning("Worker " + workerId + " failed order processing for store " + storeName + 
                                      ": " + response.getMessage());
                        replicaManager.markWorkerUnhealthy(workerId);
                    }
                    
                    return success;
                } else {
                    logger.warning("Invalid response type from worker " + workerId);
                    replicaManager.markWorkerUnhealthy(workerId);
                    return false;
                }
            }
            
        } catch (Exception e) {
            logger.warning("Failed to send order processing to worker " + workerId + ": " + e.getMessage());
            replicaManager.markWorkerUnhealthy(workerId);
            return false;
        }
    }
    
    /**
     * Create store operation data map.
     */
    private java.util.Map<String, Object> createStoreOperationData(String operation, String storeName, String storeData) {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("operation", operation);
        data.put("storeName", storeName);
        data.put("storeData", storeData);
        return data;
    }
    
    /**
     * Create product operation data map.
     */
    private java.util.Map<String, Object> createProductOperationData(String operation, String storeName, String productData) {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("operation", operation);
        data.put("storeName", storeName);
        data.put("productData", productData);
        return data;
    }
    
    /**
     * Shutdown the replication coordinator.
     */
    public void shutdown() {
        logger.info("Shutting down replication coordinator");
        executorService.shutdown();
        try {
            if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                executorService.shutdownNow();
            }
        } catch (InterruptedException e) {
            executorService.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
} 
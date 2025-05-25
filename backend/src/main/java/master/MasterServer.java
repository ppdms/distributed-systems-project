package master;

import java.net.Socket;
import java.util.logging.Logger;

import connection.ConnectionPool;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;
import server.BaseServer;

/**
 * Refactored MasterServer with reduced complexity and improved maintainability.
 * Extends BaseServer to leverage common server functionality.
 */
public class MasterServer extends BaseServer {
    private static final int DEFAULT_PORT = 8080;
    private static final Logger logger = Logger.getLogger(MasterServer.class.getName());
    
    private final WorkerHandler workerHandler;
    private final ConnectionPool connectionPool;
    private final ReplicaManager replicaManager;
    private final HealthMonitor healthMonitor;
    private final ReplicationCoordinator replicationCoordinator;
    
    public MasterServer() {
        super("MasterServer", DEFAULT_PORT);
        this.connectionPool = new ConnectionPool();
        this.replicaManager = new ReplicaManager();
        this.healthMonitor = new HealthMonitor(replicaManager);
        this.replicationCoordinator = new ReplicationCoordinator(replicaManager, connectionPool);
        this.workerHandler = new WorkerHandler(connectionPool, replicaManager, replicationCoordinator);
    }
    
    @Override
    protected int getServerPort(int defaultPort) {
        return config.getMasterPort();
    }
    
    @Override
    protected void handleConnection(Socket clientSocket) {
        executor.submit(new ClientHandler(clientSocket));
    }
    
    @Override
    public void start() {
        super.start();
        // Start health monitoring after server starts
        healthMonitor.start();
        logger.info("Active replication enabled with replication factor: " + 
                   config.getReplicationFactor());
    }
    
    @Override
    public void stop() {
        // Stop health monitoring
        if (healthMonitor != null) {
            healthMonitor.stop();
        }
        
        // Shutdown replication coordinator
        if (replicationCoordinator != null) {
            replicationCoordinator.shutdown();
        }
        
        // Shutdown connection pool
        if (connectionPool != null) {
            connectionPool.shutdown();
        }
        
        // Shutdown worker handler
        if (workerHandler != null) {
            workerHandler.shutdown();
        }
        
        // Call parent stop
        super.stop();
    }
    
    /**
     * Inner class to handle client connections.
     */
    private class ClientHandler extends server.BaseConnectionHandler {
        
        public ClientHandler(Socket socket) {
            super(socket, MasterServer.logger);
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
                    case FILTER_STORES:
                        return workerHandler.handleFilterStores(req);
                        
                    case PRODUCT_SALES_ANALYSIS:
                    case AGGREGATE_SALES_PRODUCT:
                    case AGGREGATE_SALES_STORE:
                        return workerHandler.handleAggregateQuery(req);
                        
                    case STORE_OPERATION:
                        // Handle store operations with potential broadcasting
                        return handleStoreOperation(req);
                        
                    case QUERY_OPERATION:
                        // For all queries, delegate to worker (including GET_ALL_STORES)
                        return workerHandler.processRequest(request);
                        
                    case HEALTH_CHECK:
                        return new Response("OK", "Master server is healthy", null);
                        
                    case STATUS:
                        return getServerStatus();
                        
                    default:
                        // Delegate to worker
                        return workerHandler.processRequest(request);
                }
            } catch (Exception e) {
                logger.severe("Error processing request: " + e.getMessage());
                return new Response("ERROR", "Internal server error: " + e.getMessage(), null);
            }
        }
        
        private Response getServerStatus() {
            java.util.Map<String, Object> status = new java.util.HashMap<>();
            status.put("port", port);
            status.put("activeConnections", ((java.util.concurrent.ThreadPoolExecutor)executor).getActiveCount());
            status.put("connectionPoolStats", connectionPool.getStats().toString());
            status.put("workerCount", workerHandler.getActiveWorkerCount());
            
            // Add replication statistics
            if (replicaManager != null) {
                status.put("replicationEnabled", true);
                status.put("replicationStats", replicaManager.getReplicationStats());
                status.put("healthMonitorRunning", healthMonitor.isRunning());
            } else {
                status.put("replicationEnabled", false);
            }
            
            return new Response("OK", "Master server status", status);
        }
        
        /**
         * Handle store operations with broadcasting for DELETE operations.
         */
        @SuppressWarnings("unchecked")
        private Response handleStoreOperation(Request req) {
            try {
                java.util.Map<String, Object> data = (java.util.Map<String, Object>) req.getData();
                String operation = (String) data.get("operation");
                
                // For DELETE operations, broadcast to all workers to maintain consistency
                if ("DELETE".equals(operation)) {
                    return workerHandler.handleAggregateQuery(req);
                } else {
                    // For ADD and UPDATE, use normal single-worker routing
                    Object result = workerHandler.processRequest(req);
                    return (result instanceof Response) ? (Response) result : 
                           new Response("ERROR", "Invalid response from worker", null);
                }
            } catch (Exception e) {
                logger.severe("Error handling store operation: " + e.getMessage());
                return new Response("ERROR", "Failed to process store operation: " + e.getMessage(), null);
            }
        }

    }
    
    public static void main(String[] args) {
        try {
            MasterServer master = new MasterServer();
            master.start();
        } catch (Exception e) {
            logger.severe("Failed to start Master server: " + e.getMessage());
            System.exit(1);
        }
    }
} 
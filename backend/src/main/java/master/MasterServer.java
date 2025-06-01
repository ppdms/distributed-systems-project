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
        
        // Test worker connectivity after a brief delay and start periodic health checks
        logger.info("Scheduling worker health checks to start in 3 seconds...");
        executor.submit(() -> {
            try {
                logger.info("Health check thread started, waiting 3 seconds for workers to initialize...");
                Thread.sleep(3000); // Wait 3 seconds for workers to start
                logger.info("Starting initial worker connectivity test...");
                testWorkerConnectivity();
                logger.info("Starting periodic health monitoring...");
                startPeriodicHealthChecks();
            } catch (InterruptedException e) {
                logger.warning("Health check thread interrupted: " + e.getMessage());
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                logger.severe("Error in health check thread: " + e.getMessage());
                e.printStackTrace();
            }
        });
    }
    
    private void testWorkerConnectivity() {
        logger.info("Testing worker connectivity and health status...");
        for (int i = 0; i < config.getWorkerCount(); i++) {
            String host = config.getWorkerHost(i);
            int port = config.getWorkerPort(i);
            
            // First test basic connectivity
            try (java.net.Socket testSocket = new java.net.Socket()) {
                testSocket.connect(new java.net.InetSocketAddress(host, port), 5000);
                logger.info("Worker " + i + " at " + host + ":" + port + " is reachable - testing health check");
                
                // Now test health check protocol
                if (performWorkerHealthCheck(i, host, port)) {
                    replicaManager.markWorkerHealthy(i);
                    logger.info("Worker " + i + " health check PASSED - marked as healthy");
                } else {
                    logger.warning("Worker " + i + " health check FAILED - keeping as potentially unhealthy");
                }
            } catch (Exception e) {
                logger.warning("Worker " + i + " at " + host + ":" + port + " is NOT reachable: " + e.getMessage());
                replicaManager.markWorkerUnhealthy(i);
            }
        }
    }
    
    private boolean performWorkerHealthCheck(int workerId, String host, int port) {
        try (java.net.Socket socket = new java.net.Socket(host, port);
             java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(socket.getOutputStream());
             java.io.ObjectInputStream in = new java.io.ObjectInputStream(socket.getInputStream())) {
            
            socket.setSoTimeout(5000); // 5 second timeout for health checks
            
            Request healthRequest = new Request("HEALTH_CHECK", "master-health-check");
            out.writeObject(healthRequest);
            out.flush();
            
            Object responseObj = in.readObject();
            if (responseObj instanceof Response) {
                Response response = (Response) responseObj;
                boolean isHealthy = "OK".equals(response.getStatus());
                logger.info("Worker " + workerId + " health check response: " + response.getStatus() + 
                           (response.getMessage() != null ? " - " + response.getMessage() : ""));
                return isHealthy;
            } else {
                logger.warning("Worker " + workerId + " returned invalid health check response");
                return false;
            }
        } catch (Exception e) {
            logger.warning("Worker " + workerId + " health check failed: " + e.getMessage());
            return false;
        }
    }
    
    private void startPeriodicHealthChecks() {
        // Schedule periodic health checks every 30 seconds
        executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(30000); // Wait 30 seconds
                    logger.info("Performing periodic worker health checks...");
                    testWorkerConnectivity();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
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

                    case GET_IMAGE:
                        return handleGetImage(req);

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

        /**
         * Handle GET_IMAGE requests to serve store logos and other images.
         */
        private Response handleGetImage(Request req) {
            try {
                String imagePath = (String) req.getData();
                if (imagePath == null || imagePath.trim().isEmpty()) {
                    return new Response("ERROR", "Image path is required", null);
                }

                // Construct full path (relative paths are relative to backend directory)
                java.io.File imageFile;
                if (imagePath.startsWith("/")) {
                    // Absolute path from project root
                    String projectRoot = System.getProperty("user.dir");
                    if (imagePath.startsWith("/sample-data")) {
                        imageFile = new java.io.File(projectRoot + imagePath);
                    } else {
                        imageFile = new java.io.File(imagePath);
                    }
                } else {
                    // Relative path
                    imageFile = new java.io.File(System.getProperty("user.dir"), imagePath);
                }

                if (!imageFile.exists() || !imageFile.isFile()) {
                    logger.warning("Image file not found: " + imagePath + " (resolved to: " + imageFile.getAbsolutePath() + ")");
                    return new Response("ERROR", "Image file not found: " + imagePath, null);
                }

                // Read image file as byte array
                byte[] imageData = java.nio.file.Files.readAllBytes(imageFile.toPath());
                
                logger.info("Serving image: " + imagePath + " (" + imageData.length + " bytes)");
                return new Response("OK", "Image retrieved successfully", imageData);

            } catch (Exception e) {
                logger.severe("Error reading image file: " + e.getMessage());
                return new Response("ERROR", "Failed to read image: " + e.getMessage(), null);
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

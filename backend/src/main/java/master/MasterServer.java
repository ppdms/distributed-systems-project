package master;

import config.ConfigManager;
import connection.ConnectionPool;
import java.net.Socket;
import java.util.logging.Logger;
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
    
    public MasterServer() {
        super("MasterServer", DEFAULT_PORT);
        this.connectionPool = new ConnectionPool();
        this.workerHandler = new WorkerHandler(connectionPool);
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
    public void stop() {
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
                        
                    case AGGREGATE_SALES_PRODUCT:
                    case AGGREGATE_SALES_STORE:
                        return workerHandler.handleAggregateQuery(req);
                        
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
            return new Response("OK", "Master server status", status);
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
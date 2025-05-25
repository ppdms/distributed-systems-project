package reducer;

import java.net.Socket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import config.ConfigManager;
import mapreduce.ReduceTask;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;
import server.BaseServer;

/**
 * Refactored ReducerServer with reduced complexity.
 * Extends BaseServer to leverage common functionality.
 */
public class ReducerServer extends BaseServer {
    private static final int DEFAULT_PORT = 8095;
    private static final Logger logger = Logger.getLogger(ReducerServer.class.getName());
    
    private final int reducerId;
    
    public ReducerServer() {
        this(0);
    }
    
    public ReducerServer(int reducerId) {
        super("ReducerServer-" + reducerId, calculateReducerPort(reducerId));
        this.reducerId = reducerId;
    }
    
    private static int calculateReducerPort(int reducerId) {
        ConfigManager config = ConfigManager.getInstance();
        return config.getReducerPort(reducerId);
    }
    
    @Override
    protected int getServerPort(int defaultPort) {
        return defaultPort; // The correct port is already calculated in the constructor
    }
    
    @Override
    protected void handleConnection(Socket clientSocket) {
        executor.submit(new ReduceTaskHandler(clientSocket));
    }
    
    /**
     * Inner class to handle reduce tasks.
     */
    private class ReduceTaskHandler extends server.BaseConnectionHandler {
        
        public ReduceTaskHandler(Socket socket) {
            super(socket, ReducerServer.logger);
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
                    case REDUCE_TASK:
                        return handleReduceTask(req);
                        
                    case HEALTH_CHECK:
                        return new Response("OK", "Reducer " + reducerId + " is healthy", null);
                        
                    case STATUS:
                        return getReducerStatus();
                        
                    default:
                        return new Response("ERROR", "Unsupported operation for reducer: " + type, null);
                }
            } catch (Exception e) {
                logger.severe("Error processing request: " + e.getMessage());
                return new Response("ERROR", "Internal error: " + e.getMessage(), null);
            }
        }
        
        private Response handleReduceTask(Request req) {
            if (!(req.getData() instanceof ReduceTask)) {
                return new Response("ERROR", "Invalid reduce task data", null);
            }
            
            ReduceTask task = (ReduceTask) req.getData();
            
            try {
                logger.info("Executing reduce task: " + task.getTaskId());
                
                // Execute the reduce function
                Map<String, List<String>> result = task.execute();
                
                logger.info("Reduce task completed: " + task.getTaskId() + 
                           " with " + result.size() + " keys");
                
                return new Response("OK", "Reduce task completed", result);
            } catch (Exception e) {
                logger.severe("Reduce task failed: " + e.getMessage());
                return new Response("ERROR", "Reduce task failed: " + e.getMessage(), null);
            }
        }
        
        private Response getReducerStatus() {
            Map<String, Object> status = new HashMap<>();
            status.put("reducerId", reducerId);
            status.put("port", port);
            status.put("activeConnections", ((java.util.concurrent.ThreadPoolExecutor)executor).getActiveCount());
            return new Response("OK", "Reducer status", status);
        }
    }
    
    public static void main(String[] args) {
        try {
            int reducerId = 0;
            
            // Parse command line arguments
            if (args.length > 0) {
                reducerId = Integer.parseInt(args[0]);
            }
            
            // Start reducer server
            ReducerServer reducer = new ReducerServer(reducerId);
            reducer.start();
        } catch (Exception e) {
            logger.severe("Failed to start Reducer server: " + e.getMessage());
            System.exit(1);
        }
    }
} 
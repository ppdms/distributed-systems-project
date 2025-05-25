package master;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import config.ConfigManager;
import connection.ConnectionPool;
import connection.PooledConnection;
import mapreduce.ReduceTask;
import mapreduce.Reducer;
import protocol.Request;
import protocol.RequestType;
import protocol.Response;

/**
 * Simplified handler for reducer connections using connection pooling.
 */
public class ReducerHandler {
    private static final Logger logger = Logger.getLogger(ReducerHandler.class.getName());
    
    private final ConfigManager config;
    private final ConnectionPool connectionPool;
    private final int reducerCount;
    
    public ReducerHandler(ConnectionPool connectionPool) {
        this.config = ConfigManager.getInstance();
        this.connectionPool = connectionPool;
        this.reducerCount = config.getReducerCount();
    }
    
    /**
     * Execute a reduce task on an available reducer.
     */
    public Map<String, List<String>> executeReduceTask(String taskId, 
                                                      Map<String, List<String>> data, 
                                                      Reducer reducer) throws IOException {
        // Select reducer based on task ID
        int reducerId = Math.abs(taskId.hashCode() % reducerCount);
        
        // Try primary reducer first
        try {
            return executeOnReducer(reducerId, taskId, data, reducer);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Primary reducer " + reducerId + " failed", e);
            
            // Try other reducers
            for (int i = 0; i < reducerCount; i++) {
                if (i != reducerId) {
                    try {
                        return executeOnReducer(i, taskId, data, reducer);
                    } catch (Exception e2) {
                        logger.log(Level.WARNING, "Backup reducer " + i + " failed", e2);
                    }
                }
            }
            
            throw new IOException("All reducers failed for task: " + taskId);
        }
    }
    
    /**
     * Execute reduce task on specific reducer.
     */
    @SuppressWarnings("unchecked")
    private Map<String, List<String>> executeOnReducer(int reducerId, 
                                                       String taskId,
                                                       Map<String, List<String>> data,
                                                       Reducer reducer) throws Exception {
        String host = config.getReducerHost(reducerId);
        int port = config.getReducerPort(reducerId);
        
        try (PooledConnection conn = connectionPool.getConnection(host, port)) {
            ReduceTask task = new ReduceTask(taskId, data, reducer);
            Request request = new Request(RequestType.REDUCE_TASK.getValue(), task);
            
            Object result = conn.sendRequest(request);
            
            if (result instanceof Response) {
                Response response = (Response) result;
                if ("OK".equals(response.getStatus()) && response.getData() instanceof Map) {
                    return (Map<String, List<String>>) response.getData();
                } else {
                    throw new IOException("Reduce task failed: " + response.getMessage());
                }
            }
            
            throw new IOException("Invalid response from reducer");
        }
    }
    
    /**
     * Get count of active reducers.
     */
    public int getActiveReducerCount() {
        int active = 0;
        for (int i = 0; i < reducerCount; i++) {
            try {
                String host = config.getReducerHost(i);
                int port = config.getReducerPort(i);
                try (PooledConnection conn = connectionPool.getConnection(host, port)) {
                    Request healthCheck = new Request(RequestType.HEALTH_CHECK.getValue(), null);
                    Object response = conn.sendRequest(healthCheck);
                    if (response instanceof Response && "OK".equals(((Response)response).getStatus())) {
                        active++;
                    }
                }
            } catch (Exception e) {
                // Reducer not available
            }
        }
        return active;
    }
    
    /**
     * Shutdown handler (no-op since we're using shared connection pool).
     */
    public void shutdown() {
        // Connection pool is managed by MasterServer
        logger.info("ReducerHandler shutdown");
    }
} 
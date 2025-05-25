package connection;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.logging.Logger;

import config.ConfigManager;

/**
 * Connection pool for managing reusable socket connections.
 * Reduces overhead of creating new connections for each request.
 */
public class ConnectionPool {
    private static final Logger logger = Logger.getLogger(ConnectionPool.class.getName());
    private final ConfigManager config;
    private final ConcurrentHashMap<String, BlockingQueue<PooledConnection>> pools;
    private final int maxConnectionsPerHost;
    private final long connectionTimeout;
    private volatile boolean shutdown = false;
    
    /**
     * Creates a new connection pool.
     */
    public ConnectionPool() {
        this.config = ConfigManager.getInstance();
        this.pools = new ConcurrentHashMap<>();
        this.maxConnectionsPerHost = Integer.parseInt(config.getString("pool.max.connections.per.host", "5"));
        this.connectionTimeout = config.getConnectionTimeout();
    }
    
    /**
     * Gets a connection from the pool or creates a new one if necessary.
     */
    public PooledConnection getConnection(String host, int port) throws IOException {
        String key = host + ":" + port;
        BlockingQueue<PooledConnection> pool = pools.computeIfAbsent(key, 
            k -> new LinkedBlockingQueue<>(maxConnectionsPerHost));
        
        // Try to get an existing connection
        PooledConnection conn = pool.poll();
        
        // Validate existing connection
        if (conn != null && !conn.isValid()) {
            conn.close();
            conn = null;
        }
        
        // Create new connection if needed
        if (conn == null) {
            Socket socket = createSocket(host, port);
            conn = new PooledConnection(socket, this, key);
        }
        
        return conn;
    }
    
    /**
     * Returns a connection to the pool for reuse.
     */
    void returnConnection(PooledConnection conn) {
        if (shutdown || !conn.isValid()) {
            conn.close();
            return;
        }
        
        BlockingQueue<PooledConnection> pool = pools.get(conn.getPoolKey());
        if (pool != null && !pool.offer(conn)) {
            // Pool is full, close the connection
            conn.close();
        }
    }
    
    /**
     * Creates a new socket with proper configuration.
     */
    private Socket createSocket(String host, int port) throws IOException {
        Socket socket = new Socket(host, port);
        socket.setKeepAlive(true);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout((int) connectionTimeout);
        return socket;
    }
    
    /**
     * Shuts down the connection pool and closes all connections.
     */
    public void shutdown() {
        shutdown = true;
        
        pools.forEach((key, pool) -> {
            PooledConnection conn;
            while ((conn = pool.poll()) != null) {
                conn.close();
            }
        });
        
        pools.clear();
        logger.info("Connection pool shut down");
    }
    
    /**
     * Gets statistics about the connection pool.
     */
    public ConnectionPoolStats getStats() {
        ConnectionPoolStats stats = new ConnectionPoolStats();
        pools.forEach((key, pool) -> {
            stats.addPool(key, pool.size());
        });
        return stats;
    }
    
    /**
     * Inner class representing connection pool statistics.
     */
    public static class ConnectionPoolStats {
        private final ConcurrentHashMap<String, Integer> poolSizes = new ConcurrentHashMap<>();
        
        void addPool(String key, int size) {
            poolSizes.put(key, size);
        }
        
        public int getTotalConnections() {
            return poolSizes.values().stream().mapToInt(Integer::intValue).sum();
        }
        
        public ConcurrentHashMap<String, Integer> getPoolSizes() {
            return new ConcurrentHashMap<>(poolSizes);
        }
        
        @Override
        public String toString() {
            return "ConnectionPoolStats{" +
                   "totalConnections=" + getTotalConnections() +
                   ", pools=" + poolSizes +
                   '}';
        }
    }
} 
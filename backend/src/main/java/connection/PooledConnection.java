package connection;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A pooled connection that wraps a socket and its streams.
 * Provides automatic return to pool when closed.
 */
public class PooledConnection implements AutoCloseable {
    private static final Logger logger = Logger.getLogger(PooledConnection.class.getName());
    
    private final Socket socket;
    private final ConnectionPool pool;
    private final String poolKey;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private volatile boolean closed = false;
    private long lastUsed;
    
    /**
     * Creates a new pooled connection.
     */
    public PooledConnection(Socket socket, ConnectionPool pool, String poolKey) throws IOException {
        this.socket = socket;
        this.pool = pool;
        this.poolKey = poolKey;
        this.lastUsed = System.currentTimeMillis();
        
        // Initialize streams
        this.out = new ObjectOutputStream(socket.getOutputStream());
        this.out.flush();
        this.in = new ObjectInputStream(socket.getInputStream());
    }
    
    /**
     * Sends a request and receives a response.
     */
    public Object sendRequest(Object request) throws IOException, ClassNotFoundException {
        if (closed) {
            throw new IOException("Connection is closed");
        }
        
        try {
            out.writeObject(request);
            out.flush();
            
            Object response = in.readObject();
            lastUsed = System.currentTimeMillis();
            return response;
        } catch (SocketException | EOFException e) {
            // Connection is broken, mark as closed
            closed = true;
            throw e;
        }
    }
    
    /**
     * Checks if the connection is still valid.
     */
    public boolean isValid() {
        if (closed || socket.isClosed()) {
            return false;
        }
        
        // Check if connection has been idle too long (5 minutes)
        long idleTime = System.currentTimeMillis() - lastUsed;
        if (idleTime > 300000) {
            return false;
        }
        
        // Test the socket
        try {
            socket.sendUrgentData(0xFF);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
    
    /**
     * Returns the connection to the pool.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        
        if (pool != null && isValid()) {
            // Return to pool for reuse
            pool.returnConnection(this);
        } else {
            // Actually close the connection
            forceClose();
        }
    }
    
    /**
     * Forces the connection to close without returning to pool.
     */
    public void forceClose() {
        closed = true;
        
        try {
            if (in != null) in.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing input stream", e);
        }
        
        try {
            if (out != null) out.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing output stream", e);
        }
        
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing socket", e);
        }
    }
    
    /**
     * Gets the pool key for this connection.
     */
    public String getPoolKey() {
        return poolKey;
    }
    
    /**
     * Gets the underlying socket.
     */
    public Socket getSocket() {
        return socket;
    }
} 
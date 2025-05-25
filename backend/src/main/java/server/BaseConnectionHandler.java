package server;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

import config.ConfigManager;
import protocol.Response;

/**
 * Base class for handling socket connections with common functionality.
 * Reduces code duplication across different connection handlers.
 */
public abstract class BaseConnectionHandler implements Runnable {
    protected final Socket socket;
    protected final Logger logger;
    protected final ConfigManager config;
    protected ObjectOutputStream out;
    protected ObjectInputStream in;
    protected volatile boolean connected = true;
    
    /**
     * Constructor initializes the connection handler.
     * 
     * @param socket The client socket
     * @param logger Logger instance for this handler
     */
    protected BaseConnectionHandler(Socket socket, Logger logger) {
        this.socket = socket;
        this.logger = logger;
        this.config = ConfigManager.getInstance();
    }
    
    @Override
    public void run() {
        try {
            // Initialize streams
            initializeStreams();
            
            // Log connection
            logger.info("Connection established with " + socket.getRemoteSocketAddress());
            
            // Handle requests
            while (connected && !socket.isClosed()) {
                try {
                    Object request = readRequest();
                    if (request == null) {
                        break; // Connection closed
                    }
                    
                    Object response = processRequest(request);
                    sendResponse(response);
                    
                } catch (SocketTimeoutException e) {
                    // Timeout is expected, continue
                    continue;
                } catch (EOFException e) {
                    // Connection closed by peer
                    logger.info("Connection closed by peer: " + socket.getRemoteSocketAddress());
                    break;
                } catch (IOException e) {
                    if (connected) {
                        logger.log(Level.WARNING, "IO error during request processing", e);
                    }
                    break;
                } catch (ClassNotFoundException e) {
                    logger.log(Level.SEVERE, "Class not found during deserialization", e);
                    sendErrorResponse("Invalid request format");
                }
            }
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to initialize connection", e);
        } finally {
            cleanup();
        }
    }
    
    /**
     * Initialize input and output streams.
     */
    protected void initializeStreams() throws IOException {
        out = new ObjectOutputStream(socket.getOutputStream());
        out.flush(); // Important to flush header
        in = new ObjectInputStream(socket.getInputStream());
    }
    
    /**
     * Read a request from the input stream.
     */
    protected Object readRequest() throws IOException, ClassNotFoundException {
        return in.readObject();
    }
    
    /**
     * Send a response to the output stream.
     */
    protected void sendResponse(Object response) throws IOException {
        out.writeObject(response);
        out.flush();
    }
    
    /**
     * Send an error response.
     */
    protected void sendErrorResponse(String message) {
        try {
            sendResponse(new Response("ERROR", message, null));
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to send error response", e);
        }
    }
    
    /**
     * Abstract method to process requests.
     * Must be implemented by subclasses.
     */
    protected abstract Object processRequest(Object request);
    
    /**
     * Clean up resources.
     */
    protected void cleanup() {
        connected = false;
        
        // Close streams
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
        
        // Close socket
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing socket", e);
        }
        
        logger.info("Connection closed: " + socket.getRemoteSocketAddress());
    }
    
    /**
     * Disconnect the handler.
     */
    public void disconnect() {
        connected = false;
    }
    
    /**
     * Check if the handler is still connected.
     */
    public boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }
} 
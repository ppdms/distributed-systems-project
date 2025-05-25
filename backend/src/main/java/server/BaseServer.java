package server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import config.ConfigManager;

/**
 * Base server class that provides common functionality for all server types.
 * Reduces code duplication across Master, Worker, and Reducer servers.
 */
public abstract class BaseServer {
    protected final Logger logger;
    protected final ConfigManager config;
    protected final int port;
    protected final ExecutorService executor;
    protected ServerSocket serverSocket;
    protected volatile boolean running = false;
    
    /**
     * Constructor initializes common server components.
     * 
     * @param serverName Name of the server for logging
     * @param defaultPort Default port if configuration is not available
     */
    protected BaseServer(String serverName, int defaultPort) {
        this.logger = Logger.getLogger(serverName);
        this.config = ConfigManager.getInstance();
        this.port = getServerPort(defaultPort);
        
        int threadPoolSize = config.getThreadPoolSize();
        this.executor = Executors.newFixedThreadPool(threadPoolSize);
        
        // Configure logging level
        String logLevel = config.getLogLevel();
        try {
            logger.setLevel(Level.parse(logLevel));
        } catch (IllegalArgumentException e) {
            logger.warning("Invalid log level: " + logLevel + ", using INFO");
            logger.setLevel(Level.INFO);
        }
    }
    
    /**
     * Abstract method to determine the server port from configuration.
     * Must be implemented by subclasses.
     */
    protected abstract int getServerPort(int defaultPort);
    
    /**
     * Abstract method to handle client connections.
     * Must be implemented by subclasses.
     */
    protected abstract void handleConnection(Socket clientSocket);
    
    /**
     * Starts the server and begins accepting connections.
     */
    public void start() {
        try {
            serverSocket = new ServerSocket(port);
            running = true;
            logger.info(getClass().getSimpleName() + " started on port " + port);
            
            // Register shutdown hook
            Runtime.getRuntime().addShutdownHook(new Thread(this::stop));
            
            // Accept connections
            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    configureSocket(clientSocket);
                    
                    // Handle connection in thread pool
                    executor.submit(() -> {
                        try {
                            handleConnection(clientSocket);
                        } catch (Exception e) {
                            logger.log(Level.SEVERE, "Error handling connection", e);
                        }
                    });
                } catch (IOException e) {
                    if (running) {
                        logger.log(Level.WARNING, "Error accepting connection", e);
                    }
                }
            }
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to start server on port " + port, e);
        } finally {
            stop();
        }
    }
    
    /**
     * Configures socket options for better performance and reliability.
     */
    protected void configureSocket(Socket socket) throws IOException {
        socket.setKeepAlive(true);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(config.getConnectionTimeout());
    }
    
    /**
     * Stops the server gracefully.
     */
    public void stop() {
        if (!running) {
            return;
        }
        
        running = false;
        logger.info("Stopping " + getClass().getSimpleName() + "...");
        
        // Close server socket
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error closing server socket", e);
        }
        
        // Shutdown executor
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                    logger.severe("Executor did not terminate");
                }
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        
        logger.info(getClass().getSimpleName() + " stopped.");
    }
    
    /**
     * Returns whether the server is currently running.
     */
    public boolean isRunning() {
        return running;
    }
    
    /**
     * Returns the port the server is listening on.
     */
    public int getPort() {
        return port;
    }
} 
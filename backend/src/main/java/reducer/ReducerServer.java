package reducer;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import mapreduce.ReduceTask;
import protocol.Request;
import protocol.Response;

/**
 * ReducerServer is a dedicated server for handling reduce tasks.
 * It runs independently from the Master and Worker nodes,
 * allowing for better scalability and separation of concerns.
 */
public class ReducerServer {
    private static final int DEFAULT_PORT = 8095;
    private final int port;
    private final ExecutorService threadPool;
    private ServerSocket serverSocket;
    private boolean running = false;

    /**
     * Constructor initializes the ReducerServer with default settings.
     */
    public ReducerServer() {
        this(0); // Default to first reducer
    }

    /**
     * Constructor that loads port from configuration based on reducer ID.
     */
    public ReducerServer(int reducerId) {
        this.port = loadPortFromConfig(reducerId);
        this.threadPool = Executors.newFixedThreadPool(10); // 10 concurrent reduce tasks
    }

    /**
     * Loads the port number from the configuration file.
     */
    private int loadPortFromConfig(int reducerId) {
        Properties properties = new Properties();

        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")) {
            if (input == null) {
                System.out.println("Warning: config.properties not found, using default port: " + (DEFAULT_PORT + reducerId));
                return DEFAULT_PORT + reducerId;
            }

            properties.load(input);
            String portKey = "reducer." + reducerId + ".port";

            // Try to get specific reducer port first, fall back to base reducer port + ID
            if (properties.containsKey(portKey)) {
                return Integer.parseInt(properties.getProperty(portKey));
            } else {
                int basePort = Integer.parseInt(properties.getProperty("reducer.base.port", String.valueOf(DEFAULT_PORT)));
                return basePort + reducerId;
            }
        } catch (IOException | NumberFormatException e) {
            System.out.println("Warning: Error loading configuration, using default port: " + (DEFAULT_PORT + reducerId));
            e.printStackTrace();
            return DEFAULT_PORT + reducerId;
        }
    }

    /**
     * Starts the reducer server, listening for incoming reduce tasks.
     */
    public void start() {
        try {
            serverSocket = new ServerSocket(port);
            running = true;
            System.out.println("Reducer server is running on port " + port);

            while (running) {
                Socket clientSocket = serverSocket.accept();
                clientSocket.setKeepAlive(true);
                clientSocket.setTcpNoDelay(true);

                // Handle each connection in a thread pool
                threadPool.submit(new ReduceTaskHandler(clientSocket));
            }
        } catch (IOException e) {
            if (running) {
                e.printStackTrace();
            }
        } finally {
            stop();
        }
    }

    /**
     * Stops the reducer server gracefully.
     */
    public void stop() {
        running = false;
        threadPool.shutdown();
        
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
                System.out.println("Reducer Server stopped.");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * Inner class that handles individual reduce task processing.
     */
    private class ReduceTaskHandler implements Runnable {
        private final Socket clientSocket;

        public ReduceTaskHandler(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        @Override
        public void run() {
            ObjectOutputStream out = null;
            ObjectInputStream in = null;
            try {
                out = new ObjectOutputStream(clientSocket.getOutputStream());
                out.flush(); // Flush header
                in = new ObjectInputStream(clientSocket.getInputStream());
                
                // Process requests until connection closes
                while (true) {
                    Object request;
                    try {
                        request = in.readObject();
                    } catch (EOFException eof) {
                        System.out.println("Connection closed by peer (EOF while reading request) for " + clientSocket.getRemoteSocketAddress());
                        break; // Connection closed
                    }

                    Response response = processRequest(request);
                    out.writeObject(response);
                    out.flush();
                }
            } catch (EOFException e) {
                System.out.println("Connection closed prematurely by peer (EOF during stream setup) for " + clientSocket.getRemoteSocketAddress());
            } catch (IOException e) {
                System.err.println("IOException in ReduceTaskHandler for " + clientSocket.getRemoteSocketAddress() + ": " + e.getMessage());
                e.printStackTrace();
            } catch (ClassNotFoundException e) {
                System.err.println("ClassNotFoundException in ReduceTaskHandler: " + e.getMessage());
                e.printStackTrace();
            } finally {
                try {
                    if (in != null) in.close();
                    if (out != null) out.close();
                    if (clientSocket != null && !clientSocket.isClosed()) {
                        clientSocket.close();
                    }
                } catch (IOException e) {
                     System.err.println("IOException during ReduceTaskHandler cleanup: " + e.getMessage());
                     e.printStackTrace();
                }
            }
        }

        /**
         * Processes incoming requests, primarily reduce tasks.
         */
        private Response processRequest(Object request) {
            if (!(request instanceof Request)) {
                return new Response("ERROR", "Invalid request format", null);
            }

            Request req = (Request) request;
            String requestType = req.getRequestType();
            Object requestData = req.getData();

            try {
                System.out.println("Reducer processing request: " + requestType);

                switch (requestType) {
                    case "REDUCE_TASK":
                        if (requestData instanceof ReduceTask) {
                            return executeReduceTask((ReduceTask) requestData);
                        }
                        return new Response("ERROR", "Invalid reduce task data", null);

                    case "HEALTH_CHECK":
                        return new Response("OK", "Reducer is healthy", null);

                    case "STATUS":
                        Map<String, Object> status = new HashMap<>();
                        status.put("activeThreads", ((ExecutorService) threadPool).toString());
                        status.put("port", port);
                        return new Response("OK", "Reducer status", status);

                    default:
                        return new Response("ERROR", "Unknown request type: " + requestType, null);
                }
            } catch (Exception e) {
                e.printStackTrace();
                return new Response("ERROR", "Error processing request: " + e.getMessage(), null);
            }
        }

        /**
         * Executes a reduce task and returns the result.
         */
        private Response executeReduceTask(ReduceTask reduceTask) {
            try {
                System.out.println("Executing reduce task: " + reduceTask.getTaskId());
                
                // Execute the reduce function
                Map<String, List<String>> result = reduceTask.execute();
                
                System.out.println("Reduce task completed: " + reduceTask.getTaskId() + 
                                 " with " + result.size() + " keys");
                
                // Return success response with the reduced data
                return new Response("OK", 
                        "Reduce task completed: " + reduceTask.getTaskId(),
                        result);
            } catch (Exception e) {
                e.printStackTrace();
                return new Response("ERROR", 
                        "Reduce task execution failed: " + e.getMessage(), 
                        null);
            }
        }
    }

    /**
     * Main entry point for running reducer servers.
     */
    public static void main(String[] args) {
        try {
            Properties config = new Properties();
            try (InputStream input = 
                     ReducerServer.class.getClassLoader()
                                       .getResourceAsStream("config.properties")) {
                if (input != null) {
                    config.load(input);
                }
            } catch (IOException e) {
                System.err.println("Unable to load configuration: " + e.getMessage());
            }

            // Get reducer count from config
            int reducerCount = Integer.parseInt(
                config.getProperty("reducer.count", "1")); // Default to 1 reducer

            // Start multiple reducer servers if configured
            if (reducerCount > 1) {
                for (int i = 0; i < reducerCount; i++) {
                    final int reducerId = i;
                    new Thread(() -> {
                        try {
                            new ReducerServer(reducerId).start();
                        } catch (Exception e) {
                            System.err.println("Error starting reducer " + 
                                             reducerId + ": " + e.getMessage());
                        }
                    }).start();
                }
            } else {
                // Run single reducer in main thread
                new ReducerServer(0).start();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
} 
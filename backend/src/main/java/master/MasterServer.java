package master;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import mapreduce.Mapper;
import mapreduce.Reducer;
import mapreduce.StoreFilterMapper;
import mapreduce.StoreFilterReducer;
import protocol.Request;
import protocol.Response;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * MasterServer is the main server that listens for incoming client connections.
 * It manages multiple client threads and delegates request processing to a worker handler.
 * The server is designed to handle multiple clients concurrently using a thread pool.
 */
public class MasterServer {
    private static final int DEFAULT_PORT = 8080;  // Fallback port if config fails
    private final int port;  // Port loaded from configuration
    private static final int MAX_THREADS = 10;  // Maximum number of client threads

    private final List<Thread> clientThreads;
    private final Object threadLock = new Object();  // Lock for thread synchronization
    private int activeThreads = 0;  // Counter for active threads

    private ServerSocket serverSocket;  // Socket for listening to client connections

    private final WorkerHandler workerHandler;

    /**
     * Constructor initializes the Master server with a list of client threads
     * and a worker handler for processing requests.
     * The WorkerHandler is responsible for handling the logic of processing requests
     * and managing the worker threads that perform the actual work.
     */
    public MasterServer() {
        clientThreads = new ArrayList<>();
        workerHandler = new WorkerHandler();

        // Load port from configuration file
        this.port = loadPortFromConfig();
    }

    /**
     * Loads the port number from the configuration file.
     * Falls back to default port if the configuration cannot be loaded.
     * 
     * @return The port number to use for the server
     */
    private int loadPortFromConfig() {
        Properties properties = new Properties();

        // Load properties from config file
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")) {
            if (input == null) {
                System.out.println("Warning: config.properties not found, using default port: " + DEFAULT_PORT);
                return DEFAULT_PORT;
            }

            properties.load(input);
            return Integer.parseInt(properties.getProperty("master.port", String.valueOf(DEFAULT_PORT)));
        } catch (IOException | NumberFormatException e) {
            System.out.println("Warning: Error loading configuration, using default port: " + DEFAULT_PORT);
            e.printStackTrace();
            return DEFAULT_PORT;
        }
    }

    /**
     * Start the Master server to accept client connections
     * This method creates a server socket and listens for incoming client connections
     * It uses a thread pool to handle multiple clients concurrently
     * The server will accept client connections and create a new thread for each client
     * The thread will handle the client's request and response
     */
    public void start() {
        try {
            // Create and bind the server socket to the specified port
            serverSocket = new ServerSocket(port);
            System.out.println("Master server is running on port " + port);

            // Continuously accept new client connections
            while (true) {
                Socket clientSocket = serverSocket.accept();  // Accept client connections

                // Wait until we have an available thread slot
                synchronized(threadLock) {
                    while (activeThreads >= MAX_THREADS) {
                        try {
                            threadLock.wait();  // Wait for a thread to finish
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }

                    // Create a new thread for the client
                    Thread clientThread = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                new ClientHandler(clientSocket, MasterServer.this).run();
                            } finally {
                                // Release the thread when done
                                synchronized(threadLock) {
                                    activeThreads--;
                                    threadLock.notify();  // Notify that a thread slot is available
                                }
                            }
                        }
                    });

                    clientThreads.add(clientThread);
                    activeThreads++;
                    clientThread.start();
                }
            }
        } catch (IOException e) {
            // Handle exceptions such as connection problems
            e.printStackTrace();
        } finally {
            // Ensure server resources are properly released
            stop();
        }
    }

    /**
     * Stops the server by closing the server socket.
     * This method ensures proper cleanup of resources when the server shuts down.
     */
    public void stop() {
        try {
            // Close the server socket if it's not already closed
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
                System.out.println("Master Server stopped.");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * Process client request by delegating to the worker handler
     */
    public Object processRequest(Object request) {
        // Check if it's a filter request and handle it via MapReduce
        if (request instanceof Request) {
            Request req = (Request) request;
            if ("FILTER_STORES".equals(req.getRequestType()) && req.getData() instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> criteria = (Map<String, Object>) req.getData();
                // Execute distributed filtering
                List<Map<String, Object>> results = filterStoresByDistributedMapReduce(criteria);
                // Wrap results in a Response object
                return new Response("OK", "Filtered stores retrieved", results);
            }
            // Handle manager aggregation queries here if needed (broadcast)
            if ("AGGREGATE_SALES_PRODUCT".equals(req.getRequestType())) {
                 // Delegate to WorkerHandler for broadcasting and aggregation
                 return workerHandler.handleAggregateQuery(req);
            }
            if ("AGGREGATE_SALES_STORE".equals(req.getRequestType())) {
                 // Delegate to WorkerHandler for broadcasting and aggregation
                 return workerHandler.handleAggregateQuery(req);
            }
        }
        // Default: delegate other requests directly to a single worker via WorkerHandler
        return workerHandler.processRequest(request);
    }

    /**
     * Executes a MapReduce job across worker nodes.
     * This version seems intended for general MR jobs where input is pre-partitioned.
     * It might not be directly used for the filtering use case which starts with criteria.
     */
    // public Map<String, List<String>> executeMapReduceJob(
    //         Map<String, List<String>> inputData,
    //         Mapper mapper,
    //         Reducer reducer) {
    //     // ... (original implementation using MapReduceFramework locally might be deprecated/unused)
    // }

    /**
     * Filter stores based on criteria using DISTRIBUTED MapReduce via WorkerHandler.
     */
    public List<Map<String, Object>> filterStoresByDistributedMapReduce(Map<String, Object> criteria) {
        System.out.println("Master initiating distributed store filtering with criteria: " + criteria);
        try {
            Mapper mapper = new StoreFilterMapper(criteria); 
            Reducer reducer = new StoreFilterReducer();

            Map<String, List<String>> mapReduceResult = workerHandler.executeDistributedMapReduceJob(mapper, reducer);

            List<Map<String, Object>> matchingStores = new ArrayList<>();
            if (mapReduceResult.containsKey("filtered_stores")) { 
                for (String storeStr : mapReduceResult.get("filtered_stores")) {
                    try {
                       // Use robust JSON deserialization
                       Map<String, Object> store = deserializeMap(storeStr);
                       matchingStores.add(store);
                    } catch (Exception e) {
                         System.err.println("Error deserializing store from MapReduce result: " + storeStr + " - " + e.getMessage());
                    }
                }
            }
             System.out.println("Master received " + matchingStores.size() + " filtered stores from distributed MR.");
            return matchingStores;

        } catch (Exception e) {
            System.err.println("Error executing distributed MapReduce job for store filtering: " + e.getMessage());
            e.printStackTrace();
            return new ArrayList<>();
        }
    }

    /**
     * Serializes a Map to a JSON String using org.json library.
     */
    private String serializeMap(Map<String, Object> map) {
        return new JSONObject(map).toString();
    }

    /**
     * Serializes a Collection to a JSON Array String using org.json library.
     * Note: This specific method might not be directly needed if JSONObject handles lists correctly.
     */
    private String serializeCollection(Collection<?> collection) {
        return new JSONArray(collection).toString();
    }

    /**
     * Deserializes a Map from a JSON String using org.json library.
     */
    private Map<String, Object> deserializeMap(String jsonStr) throws JSONException {
        Map<String, Object> map = new HashMap<>();
        if (jsonStr == null || jsonStr.isEmpty()) {
            return map;
        }
        JSONObject jsonObject = new JSONObject(jsonStr);
        for (String key : jsonObject.keySet()) {
            // Convert JSONArray back to List, JSONObject back to Map if needed recursively
            Object value = jsonObject.get(key);
            if (value instanceof JSONArray) {
                value = toList((JSONArray) value);
            } else if (value instanceof JSONObject) {
                value = toMap((JSONObject) value);
            }
            map.put(key, value);
        }
        return map;
    }

    // Helper method to convert JSONObject to Map (for nested structures)
    private Map<String, Object> toMap(JSONObject jsonObject) throws JSONException {
        Map<String, Object> map = new HashMap<>();
        Iterator<String> keys = jsonObject.keys();
        while(keys.hasNext()) {
            String key = keys.next();
            Object value = jsonObject.get(key);
            if (value instanceof JSONArray) {
                value = toList((JSONArray) value);
            } else if (value instanceof JSONObject) {
                value = toMap((JSONObject) value);
            }
            map.put(key, value);
        }
        return map;
    }

    // Helper method to convert JSONArray to List (for nested structures)
    private List<Object> toList(JSONArray array) throws JSONException {
        List<Object> list = new ArrayList<>();
        for(int i = 0; i < array.length(); i++) {
            Object value = array.get(i);
            if (value instanceof JSONArray) {
                value = toList((JSONArray) value);
            } else if (value instanceof JSONObject) {
                value = toMap((JSONObject) value);
            }
            list.add(value);
        }
        return list;
    }

    public static void main(String[] args) {
        try {
            // Start the Master server
            MasterServer master = new MasterServer();
            master.start();
        } catch (Exception e) {
            System.err.println("Error starting Master server: " + e.getMessage());
        }
    }
}


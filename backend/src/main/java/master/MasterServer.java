package master;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import mapreduce.Mapper;
import mapreduce.Reducer;
import mapreduce.MapReduceFramework;
import mapreduce.StoreFilterMapper;
import mapreduce.StoreFilterReducer;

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
        return workerHandler.processRequest(request);
    }

    /**
     * Executes a MapReduce job across worker nodes
     */
    public Map<String, List<String>> executeMapReduceJob(
            Map<String, List<String>> inputData,
            Mapper mapper,
            Reducer reducer) {
            
        try {
            // Create the MapReduce framework with worker count
            int workerCount = workerHandler.getWorkerCount();
            MapReduceFramework framework = new MapReduceFramework(workerCount);

            // Execute the job
            return framework.execute(inputData, mapper, reducer);
        } catch (Exception e) {
            e.printStackTrace();
            return new HashMap<>();
        }
    }

    /**
     * Filter stores based on criteria using MapReduce
     */
    public List<Map<String, Object>> filterStoresByMapReduce(Map<String, Object> criteria) {
        try {
            // Create input data for MapReduce job
            Map<String, List<String>> inputData = new HashMap<>();

            // Fetch all stores from the worker handler
            protocol.Request getAllStoresRequest = new protocol.Request("QUERY_OPERATION", "GET_ALL_STORES");
            protocol.Response response = (protocol.Response) workerHandler.processRequest(getAllStoresRequest);

            if (response.getStatus().equals("OK")) {
                List<Map<String, Object>> storesList = (List<Map<String, Object>>) response.getData();

                for (int i = 0; i < storesList.size(); i++) {
                    String storeStr = serializeMap(storesList.get(i));
                    inputData.put("store-" + i, Collections.singletonList(storeStr));
                }

                // Create mapper and reducer instances
                Mapper mapper = new StoreFilterMapper(criteria);
                Reducer reducer = new StoreFilterReducer();

                // Execute the MapReduce job
                Map<String, List<String>> result = executeMapReduceJob(inputData, mapper, reducer);

                // Extract filtered stores from the result
                List<Map<String, Object>> matchingStores = new ArrayList<>();
                if (result.containsKey("filtered_stores")) {
                    for (String storeStr : result.get("filtered_stores")) {
                        Map<String, Object> store = deserializeMap(storeStr);
                        matchingStores.add(store);
                    }
                }

                return matchingStores;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return new ArrayList<>();
    }

    /**
     * Serializes a Map to a String using JSON format.
     * Used for passing data to the MapReduce framework.
     * 
     * @return The JSON string representation of the map
     */
    private String serializeMap(Map<String, Object> map) {
        try {
            StringBuilder json = new StringBuilder("{");
            boolean first = true;

            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if (!first) {
                    json.append(",");
                }
                first = false;

                json.append("\"").append(entry.getKey()).append("\":");
                Object value = entry.getValue();

                if (value == null) {
                    json.append("null");
                } else if (value instanceof String) {
                    json.append("\"").append(((String) value).replace("\"", "\\\"")).append("\"");
                } else if (value instanceof Number) {
                    json.append(value);
                } else if (value instanceof Boolean) {
                    json.append(value);
                } else if (value instanceof Collection) {
                    json.append(serializeCollection((Collection<?>) value));
                } else if (value instanceof Map) {
                    json.append(serializeMap((Map<String, Object>) value));
                } else {
                    // For other types, use toString() as fallback
                    json.append("\"").append(value.toString().replace("\"", "\\\"")).append("\"");
                }
            }
            json.append("}");
            return json.toString();
        } catch (Exception e) {
            System.err.println("Error serializing map: " + e.getMessage());
            return "{}";
        }
    }

    /**
     * Helper method to serialize collections to JSON arrays
     */
    private String serializeCollection(Collection<?> collection) {
        StringBuilder json = new StringBuilder("[");
        boolean first = true;

        for (Object item : collection) {
            if (!first) {
                json.append(",");
            }
            first = false;

            if (item == null) {
                json.append("null");
            } else if (item instanceof String) {
                json.append("\"").append(((String) item).replace("\"", "\\\"")).append("\"");
            } else if (item instanceof Number) {
                json.append(item);
            } else if (item instanceof Boolean) {
                json.append(item);
            } else if (item instanceof Collection) {
                json.append(serializeCollection((Collection<?>) item));
            } else if (item instanceof Map) {
                json.append(serializeMap((Map<String, Object>) item));
            } else {
                json.append("\"").append(item.toString().replace("\"", "\\\"")).append("\"");
            }
        }

        json.append("]");
        return json.toString();
    }

    /**
     * Deserializes a JSON string back to a Map.
     * Used for processing results from the MapReduce framework.
     * 
     * @return The deserialized map
     */
    private Map<String, Object> deserializeMap(String jsonStr) {
        if (jsonStr == null || jsonStr.isEmpty() || !jsonStr.startsWith("{") || !jsonStr.endsWith("}")) {
            return new HashMap<>();
        }

        try {
            // This is a simple implementation - a production system would use a proper JSON parser
            Map<String, Object> result = new HashMap<>();

            // Strip the outer braces
            String content = jsonStr.substring(1, jsonStr.length() - 1).trim();
            if (content.isEmpty()) {
                return result;
            }

            // Split by commas not inside quotes or brackets
            List<String> entries = splitJsonEntries(content);

            for (String entry : entries) {
                // Find the first colon outside quotes
                int colonPos = findFirstUnquotedChar(entry, ':');
                if (colonPos < 0) continue;

                // Get key (removing quotes)
                String key = entry.substring(0, colonPos).trim();
                if (key.startsWith("\"") && key.endsWith("\"")) {
                    key = key.substring(1, key.length() - 1);
                }

                // Get value
                String valueStr = entry.substring(colonPos + 1).trim();
                Object value;

                if (valueStr.equals("null")) {
                    value = null;
                } else if (valueStr.startsWith("\"") && valueStr.endsWith("\"")) {
                    // String value
                    value = valueStr.substring(1, valueStr.length() - 1);
                } else if (valueStr.equals("true") || valueStr.equals("false")) {
                    // Boolean value
                    value = Boolean.parseBoolean(valueStr);
                } else if (valueStr.startsWith("[") && valueStr.endsWith("]")) {
                    // Array value - simplified handling
                    value = new ArrayList<>();
                } else if (valueStr.startsWith("{") && valueStr.endsWith("}")) {
                    // Object value
                    value = deserializeMap(valueStr);
                } else {
                    // Try to parse as number
                    try {
                        if (valueStr.contains(".")) {
                            value = Double.parseDouble(valueStr);
                        } else {
                            value = Long.parseLong(valueStr);
                        }
                    } catch (NumberFormatException e) {
                        // Fallback to string if not a valid number
                        value = valueStr;
                    }
                }

                result.put(key, value);
            }

            return result;
        } catch (Exception e) {
            System.err.println("Error deserializing JSON: " + e.getMessage());
            return new HashMap<>();
        }
    }

    /**
     * Helper method to split JSON string into entries, respecting nested structures
     */
    private List<String> splitJsonEntries(String jsonContent) {
        List<String> entries = new ArrayList<>();
        int start = 0;
        int depth = 0;
        boolean inQuotes = false;
        char prevChar = 0;

        for (int i = 0; i < jsonContent.length(); i++) {
            char c = jsonContent.charAt(i);

            if (c == '"' && prevChar != '\\') {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                } else if (c == ',' && depth == 0) {
                    entries.add(jsonContent.substring(start, i).trim());
                    start = i + 1;
                }
            }

            prevChar = c;
        }

        // Add the last entry
        if (start < jsonContent.length()) {
            entries.add(jsonContent.substring(start).trim());
        }

        return entries;
    }

    /**
     * Helper method to find the first occurrence of a character not inside quotes
     */
    private int findFirstUnquotedChar(String text, char target) {
        boolean inQuotes = false;
        char prevChar = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            if (c == '"' && prevChar != '\\') {
                inQuotes = !inQuotes;
            } else if (!inQuotes && c == target) {
                return i;
            }

            prevChar = c;
        }

        return -1;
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

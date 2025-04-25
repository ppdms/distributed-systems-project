package master;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.*;
import mapreduce.Mapper;
import mapreduce.Reducer;
import enums.ConnectionState;

/**
 * WorkerHandler manages the connection and communication with multiple worker nodes.
 * It distributes tasks, handles load balancing, and collects results.
 * This implementation uses traditional Java synchronization primitives (synchronized, wait, notify).
 */
public class WorkerHandler {
    private static final int DEFAULT_WORKER_COUNT = 5;
    private final Map<Integer, WorkerConnection> workerConnections;
    private final Object workerMapLock = new Object();  // Lock for workerConnections map
    private final Properties config;

    private Map<Integer, Boolean> circuitBreakers = new HashMap<>();
    private static final long CIRCUIT_RESET_TIME = 30000;  // 30 seconds

    /**
     * Constructor that initializes the handler and establishes connections with workers.
     */
    public WorkerHandler() {
        this.workerConnections = new HashMap<>();
        this.config = loadConfig();
        initializeWorkers();
    }

    /**
     * Loads configuration from the properties file.
     */
    private Properties loadConfig() {
        Properties properties = new Properties();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")) {
            if (input != null) {
                properties.load(input);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return properties;
    }

    /**
     * Initializes connections to all worker nodes based on configuration.
     */
    private void initializeWorkers() {
        int workerCount = Integer.parseInt(config.getProperty("worker.count", String.valueOf(DEFAULT_WORKER_COUNT)));

        for (int i = 0; i < workerCount; i++) {
            try {
                // Get worker host and port from config
                String workerHost = config.getProperty("worker.host", "localhost");
                int workerPort = Integer.parseInt(config.getProperty("worker." + i + ".port", 
                                 String.valueOf(Integer.parseInt(config.getProperty("worker.base.port", "8090")) + i)));

                // Connect to the worker
                Socket socket = new Socket(workerHost, workerPort);
                WorkerConnection connection = new WorkerConnection(i, socket);

                // Synchronize access to the shared map
                synchronized (workerMapLock) {
                    workerConnections.put(i, connection);
                }

                // Start a thread to handle communication with this worker
                Thread workerThread = new Thread(connection);
                workerThread.setName("Worker-" + i + "-Handler");
                workerThread.start();

                System.out.println("Connected to worker " + i + " at " + workerHost + ":" + workerPort);
            } catch (IOException e) {
                System.err.println("Failed to connect to worker " + i + ": " + e.getMessage());
            }
        }
    }

    /**
     * Handles a request by selecting a worker and forwarding the request and returns the response from the worker.
     */
    public Object processRequest(Object request) {
        synchronized (workerMapLock) {
            if (workerConnections.isEmpty()) {
                return new protocol.Response("ERROR", "No workers available", null);
            }
        }

        // Select a worker using a simple round-robin approach
        int workerId = selectWorker(request);
        WorkerConnection worker;

        synchronized (workerMapLock) {
            worker = workerConnections.get(workerId);

            // Check if the circuit breaker is open for this worker
            if (worker != null && worker.isCircuitOpen()) {
                System.out.println("Circuit breaker open for worker " + workerId + ", trying another worker");
                worker = null;  // Force selection of another worker
            }

            // If selected worker is not available, try to reconnect
            if (worker == null) {
                try {
                    reconnectToWorker(workerId);
                    worker = workerConnections.get(workerId);
                } catch (IOException e) {
                    System.err.println("Failed to reconnect to worker " + workerId + ": " + e.getMessage());
                }

                // If reconnection failed, try the next available worker
                if (worker == null) {
                    for (Integer id : workerConnections.keySet()) {
                        worker = workerConnections.get(id);
                        if (worker != null) {
                            workerId = id;
                            break;
                        }
                    }
                }
            }
        }

        if (worker == null) {
            return new protocol.Response("ERROR", "Selected worker unavailable", null);
        }

        try {
            return worker.sendRequest(request);
        } catch (IOException e) {
            // If there's an error with this worker, try another one
            synchronized (workerMapLock) {
                workerConnections.remove(workerId);
            }
            if (!workerConnections.isEmpty()) {
                return processRequest(request);
            } else {
                return new protocol.Response("ERROR", "All workers failed", null);
            }
        }
    }

    /**
     * Attempts to reconnect to a worker that has been disconnected
     */
    private void reconnectToWorker(int workerId) throws IOException {
        String workerHost = config.getProperty("worker.host", "localhost");
        int workerPort = Integer.parseInt(config.getProperty("worker." + workerId + ".port", 
                         String.valueOf(Integer.parseInt(config.getProperty("worker.base.port", "8090")) + workerId)));

        // Connect to the worker
        Socket socket = new Socket(workerHost, workerPort);
        WorkerConnection connection = new WorkerConnection(workerId, socket);

        // Add to active connections
        synchronized (workerMapLock) {
            workerConnections.put(workerId, connection);
        }

        // Start a thread to handle communication with this worker
        Thread workerThread = new Thread(connection);
        workerThread.setName("Worker-" + workerId + "-Handler");
        workerThread.start();

        System.out.println("Reconnected to worker " + workerId + " at " + workerHost + ":" + workerPort);
    }

    /**
     * Selects a worker for processing a request using an appropriate strategy
     * based on request type.
     */
    private int selectWorker(Object request) {
        int workerSize;
        workerSize = getWorkerCount();
        if (workerSize == 0) return 0;

        if (request instanceof protocol.Request) {
            protocol.Request req = (protocol.Request) request;
            String requestType = req.getRequestType();
            Object requestData = req.getData();

            // For MapReduce map tasks, select based on task ID for even distribution
            if (requestType.equals("MAP_TASK") && requestData instanceof mapreduce.MapTask) {
                mapreduce.MapTask mapTask = (mapreduce.MapTask) requestData;
                // Use task ID for hashing
                return Math.abs(mapTask.getTaskId().hashCode() % workerSize);
            }

            // For MapReduce reduce tasks, use a similar approach
            else if (requestType.equals("REDUCE_TASK") && requestData instanceof mapreduce.ReduceTask) {
                mapreduce.ReduceTask reduceTask = (mapreduce.ReduceTask) requestData;
                // Use task ID for hashing
                return Math.abs(reduceTask.getTaskId().hashCode() % workerSize);
            }

            // Store operations should be directed to the same worker for consistent state
            else if (requestType.equals("STORE_OPERATION")) {
                Map<String, Object> operationData = (Map<String, Object>) req.getData();
                String storeName = (String) operationData.get("storeName");
                if (storeName != null) {
                    // Use store name for hashing
                    return Math.abs(storeName.hashCode() % workerSize);
                }
                // If no storeName, use operation type for hashing
                String operation = (String) operationData.get("operation");
                return Math.abs(operation.hashCode() % workerSize);
            }

            // Product operations should go to the same worker as the associated store
            else if (requestType.equals("PRODUCT_OPERATION")) {
                Map<String, Object> operationData = (Map<String, Object>) req.getData();
                String storeName = (String) operationData.get("storeName");
                if (storeName != null) {
                    // Use store name for hashing
                    return Math.abs(storeName.hashCode() % workerSize);
                }
            }

            // Query operations can be distributed more evenly
            else if (requestType.equals("QUERY_OPERATION")) {
                String query = (String) req.getData();
                // Use query string for hashing
                return Math.abs(query.hashCode() % workerSize);
            }

            // Order processing should be directed based on store ID for consistency
            else if (requestType.equals("ORDER_PROCESSING")) {
                if (requestData instanceof Map) {
                    Map<String, Object> orderData = (Map<String, Object>) requestData;
                    String storeId = (String) orderData.get("storeId");
                    if (storeId != null) {
                        // Use store ID for hashing
                        return Math.abs(storeId.hashCode() % workerSize);
                    }
                }
            }

            // Default: use the request type for hashing
            return Math.abs(requestType.hashCode() % workerSize);
        }

        // If not a Request object or we can't determine a better strategy,
        // use a simple time-based approach for even distribution
        return (int)(System.nanoTime() % workerSize);
    }

    /**
     * Returns the current count of available worker nodes.
     */
    public int getWorkerCount() {
        synchronized (workerMapLock) {
            return workerConnections.size();
        }
    }

    /**
     * Executes a MapReduce job by distributing map and reduce tasks across workers.
     * 
     * @return The combined results from all reduce tasks
     */
    public Map<String, List<String>> executeMapReduceJob(
            List<Map<String, List<String>>> mapInputPartitions,
            Mapper mapper,
            Reducer reducer) {

        try {
            // Step 1: Execute map tasks using worker threads
            final List<Map<String, List<String>>> mapOutputs = new ArrayList<>();
            final List<Thread> mapThreads = new ArrayList<>();
            final List<MapTaskResult> mapResults = new ArrayList<>();
            final Object mapLock = new Object();

            // Submit map tasks to worker threads
            for (int i = 0; i < mapInputPartitions.size(); i++) {
                final int taskId = i;
                final Map<String, List<String>> partition = mapInputPartitions.get(i);
                final MapTaskResult result = new MapTaskResult();
                mapResults.add(result);

                Thread mapThread = new Thread(() -> {
                    try {
                        // Create a map task with a unique ID
                        String mapTaskId = "map-" + taskId;
                        mapreduce.MapTask mapTask = new mapreduce.MapTask(mapTaskId, partition, mapper);

                        // Send the task to a worker
                        protocol.Request request = new protocol.Request("MAP_TASK", mapTask);
                        protocol.Response response = (protocol.Response) processRequest(request);

                        synchronized (mapLock) {
                            if (response.getStatus().equals("OK")) {
                                result.setResult((Map<String, List<String>>) response.getData());
                            } else {
                                System.err.println("Map task failed: " + response.getMessage());
                                result.setResult(new HashMap<>());
                            }
                            result.setCompleted(true);
                            mapLock.notifyAll();
                        }
                    } catch (Exception e) {
                        synchronized (mapLock) {
                            result.setError(e);
                            result.setCompleted(true);
                            mapLock.notifyAll();
                        }
                    }
                });

                mapThread.setName("MapTask-" + taskId);
                mapThread.start();
                mapThreads.add(mapThread);
            }

            // Wait for all map tasks to complete
            synchronized (mapLock) {
                boolean allCompleted;
                do {
                    allCompleted = true;
                    for (MapTaskResult result : mapResults) {
                        if (!result.isCompleted()) {
                            allCompleted = false;
                            break;
                        }
                    }

                    if (!allCompleted) {
                        try {
                            mapLock.wait(1000);  // Wait with timeout to prevent deadlock
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw e;
                        }
                    }
                } while (!allCompleted);

                // Collect results and check for errors
                for (MapTaskResult result : mapResults) {
                    if (result.getError() != null) {
                        throw result.getError();
                    }
                    mapOutputs.add(result.getResult());
                }
            }

            // Step 2: Shuffle - combine map outputs by key
            Map<String, List<String>> shuffledData = new HashMap<>();

            for (Map<String, List<String>> mapOutput : mapOutputs) {
                for (Map.Entry<String, List<String>> entry : mapOutput.entrySet()) {
                    String key = entry.getKey();
                    List<String> values = entry.getValue();

                    if (!shuffledData.containsKey(key)) {
                        shuffledData.put(key, new ArrayList<>());
                    }

                    shuffledData.get(key).addAll(values);
                }
            }

            // Step 3: Partition shuffled data for reduce tasks
            int reducerCount = Math.min(getWorkerCount(), 10);  // Cap at 10 reducers
            List<Map<String, List<String>>> reducePartitions = partitionForReduce(shuffledData, reducerCount);

            // Step 4: Execute reduce tasks using worker threads
            final List<Map<String, List<String>>> reduceOutputs = new ArrayList<>();
            final List<Thread> reduceThreads = new ArrayList<>();
            final List<ReduceTaskResult> reduceResults = new ArrayList<>();
            final Object reduceLock = new Object();

            // Submit reduce tasks to worker threads
            for (int i = 0; i < reducePartitions.size(); i++) {
                final int taskId = i;
                final Map<String, List<String>> partition = reducePartitions.get(i);
                final ReduceTaskResult result = new ReduceTaskResult();
                reduceResults.add(result);

                Thread reduceThread = new Thread(() -> {
                    try {
                        // Create a reduce task with a unique ID
                        String reduceTaskId = "reduce-" + taskId;
                        mapreduce.ReduceTask reduceTask = new mapreduce.ReduceTask(reduceTaskId, partition, reducer);

                        // Send the task to a worker
                        protocol.Request request = new protocol.Request("REDUCE_TASK", reduceTask);
                        protocol.Response response = (protocol.Response) processRequest(request);

                        synchronized (reduceLock) {
                            if (response.getStatus().equals("OK")) {
                                result.setResult((Map<String, List<String>>) response.getData());
                            } else {
                                System.err.println("Reduce task failed: " + response.getMessage());
                                result.setResult(new HashMap<>());
                            }
                            result.setCompleted(true);
                            reduceLock.notifyAll();
                        }
                    } catch (Exception e) {
                        synchronized (reduceLock) {
                            result.setError(e);
                            result.setCompleted(true);
                            reduceLock.notifyAll();
                        }
                    }
                });

                reduceThread.setName("ReduceTask-" + taskId);
                reduceThread.start();
                reduceThreads.add(reduceThread);
            }

            // Wait for all reduce tasks to complete
            synchronized (reduceLock) {
                boolean allCompleted;
                do {
                    allCompleted = true;
                    for (ReduceTaskResult result : reduceResults) {
                        if (!result.isCompleted()) {
                            allCompleted = false;
                            break;
                        }
                    }

                    if (!allCompleted) {
                        try {
                            reduceLock.wait(1000); // Wait with timeout to prevent deadlock
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw e;
                        }
                    }
                } while (!allCompleted);

                // Collect results and check for errors
                for (ReduceTaskResult result : reduceResults) {
                    if (result.getError() != null) {
                        throw result.getError();
                    }
                    reduceOutputs.add(result.getResult());
                }
            }

            // Step 5: Combine reduce outputs
            Map<String, List<String>> finalResults = new HashMap<>();

            for (Map<String, List<String>> reduceOutput : reduceOutputs) {
                finalResults.putAll(reduceOutput);
            }

            // Interrupt all threads that might still be running
            for (Thread t : mapThreads) {
                if (t.isAlive()) {
                    t.interrupt();
                }
            }
            for (Thread t : reduceThreads) {
                if (t.isAlive()) {
                    t.interrupt();
                }
            }

            return finalResults;
        } catch (Exception e) {
            e.printStackTrace();
            return new HashMap<>();
        }
    }

    /**
     * Partitions data for reduce tasks by distributing keys evenly.
     */
    private List<Map<String, List<String>>> partitionForReduce(
            Map<String, List<String>> shuffledData, int partitionCount) {

        List<Map<String, List<String>>> partitions = new ArrayList<>();
        for (int i = 0; i < partitionCount; i++) {
            partitions.add(new HashMap<>());
        }

        int keyCount = 0;
        for (String key : shuffledData.keySet()) {
            int partitionIndex = keyCount % partitionCount;
            partitions.get(partitionIndex).put(key, shuffledData.get(key));
            keyCount++;
        }

        return partitions;
    }

    /**
     * Helper class to track the result of a map task
     */
    private static class MapTaskResult {
        private Map<String, List<String>> result;
        private Exception error;
        private boolean completed;

        public MapTaskResult() {
            this.completed = false;
        }

        public Map<String, List<String>> getResult() {
            return result;
        }

        public void setResult(Map<String, List<String>> result) {
            this.result = result;
        }

        public Exception getError() {
            return error;
        }

        public void setError(Exception error) {
            this.error = error;
        }

        public boolean isCompleted() {
            return completed;
        }

        public void setCompleted(boolean completed) {
            this.completed = completed;
        }
    }

    /**
     * Helper class to track the result of a reduce task
     */
    private static class ReduceTaskResult {
        private Map<String, List<String>> result;
        private Exception error;
        private boolean completed;

        public ReduceTaskResult() {
            this.completed = false;
        }

        public Map<String, List<String>> getResult() {
            return result;
        }

        public void setResult(Map<String, List<String>> result) {
            this.result = result;
        }

        public Exception getError() {
            return error;
        }

        public void setError(Exception error) {
            this.error = error;
        }

        public boolean isCompleted() {
            return completed;
        }

        public void setCompleted(boolean completed) {
            this.completed = completed;
        }
    }

    /**
     * Inner class representing a connection to a worker.
     */
    private class WorkerConnection implements Runnable {
        private final int workerId;
        private Socket socket;
        private ObjectOutputStream out;
        private ObjectInputStream in;

        private ConnectionState state = ConnectionState.CONNECTED;
        private int retryCount = 0;
        private static final int MAX_RETRIES = 3;

        private final Object lockObject = new Object();
        private final List<WorkerRequest> requestQueue = new ArrayList<>();  // Queue of requests
        private final Object queueLock = new Object();  // Lock for the request queue        

        public WorkerConnection(int workerId, Socket socket) throws IOException {
            this.workerId = workerId;
            this.socket = socket;
            this.out = new ObjectOutputStream(socket.getOutputStream());
            this.in = new ObjectInputStream(socket.getInputStream());
        }

        @Override
        public void run() {
            try {
                while (!Thread.currentThread().isInterrupted() && !socket.isClosed()) {
                    WorkerRequest request = null;

                    // Wait for and get next request from queue
                    synchronized (queueLock) {
                        while (requestQueue.isEmpty()) {
                            queueLock.wait();
                        }

                        if (!requestQueue.isEmpty()) {
                            request = requestQueue.remove(0);
                        }
                    }

                    // Process the request if we got one
                    if (request != null) {
                        processQueuedRequest(request);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                System.err.println("Error in worker connection: " + e.getMessage());
                closeConnection();
            }
        }

        /**
         * Sends a request to this worker and returns the response.
         */
        public Object sendRequest(Object request) throws IOException {
            // First check if circuit breaker is open for this worker
            if (isCircuitOpen()) {
                throw new IOException("Circuit breaker open for worker " + workerId);
            }

            // Check connection state and attempt reconnect if needed
            if (state == ConnectionState.DISCONNECTED) {
                try {
                    // Try to reconnect before sending
                    reopenConnection();
                } catch (IOException e) {
                    // Open the circuit breaker to prevent further attempts
                    openCircuit();
                    System.err.println("Failed to reestablish connection to worker " + workerId);
                    throw e;
                }
            }

            WorkerRequest workerRequest = new WorkerRequest(request);

            // Add request to queue and notify waiting thread
            synchronized (queueLock) {
                requestQueue.add(workerRequest);
                queueLock.notify();
            }

            // Wait for response with timeout
            synchronized (workerRequest) {
                try {
                    long startTime = System.currentTimeMillis();
                    long timeToWait = 10000;  // 10 seconds timeout
                    
                    while (!workerRequest.isProcessed() && timeToWait > 0) {
                        workerRequest.wait(timeToWait);
                        timeToWait = 10000 - (System.currentTimeMillis() - startTime);
                    }

                    if (!workerRequest.isProcessed()) {
                        throw new IOException("Request timed out");
                    }
                    return workerRequest.getResponse();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Request interrupted");
                }
            }
        }

        /**
         * Process a request from the queue.
         */
        private void processQueuedRequest(WorkerRequest request) throws IOException {
            synchronized (lockObject) {
                try {
                    // Send the request to the worker
                    out.writeObject(request.getRequest());
                    out.flush();

                    // Reset retry count on successful send
                    retryCount = 0;

                    // Wait for the response
                    Object response = in.readObject();

                    // Stores the received response in the WorkerRequest wrapper object
                    request.setResponse(response);
                } catch (ClassNotFoundException e) {
                    request.setResponse(new protocol.Response("ERROR", "Invalid response type", null));
                } catch (IOException e) {
                    // Don't immediately close the connection - try retrying first
                    if (retryCount < MAX_RETRIES) {
                        retryCount++;
                        int backoffTime = (int)(1000 * Math.pow(2, retryCount-1));  // Exponential backoff
                        System.err.println("IO error with worker " + workerId + ", retry " + retryCount + "/" + MAX_RETRIES + ": " + e.getMessage());

                        // Wait before retrying
                        try {
                            Thread.sleep(backoffTime);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }

                        // Try again with the same request (recursive call)
                        processQueuedRequest(request);
                        return;
                    }

                    // If we've exhausted retries, open the circuit breaker
                    if (retryCount >= MAX_RETRIES) {
                        System.err.println("Opening circuit breaker for worker " + workerId + " after " + MAX_RETRIES + " failed attempts");
                        openCircuit();
                    }

                    // Only close the connection if we've exhausted retries
                    System.err.println("Closing connection to worker " + workerId + " after " + MAX_RETRIES + " failed attempts");
                    closeConnection();
                    throw e;
                } finally {
                    // Mark the request as processed and notify waiting thread
                    synchronized (request) {
                        request.setProcessed(true);
                        request.notify();
                    }
                }
            }
        }

        /**
         * Closes the connection to the worker.
         */
        private void closeConnection() {
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }

            // Set state but don't remove from connections map
            // This allows the same worker ID to be reused
            state = ConnectionState.DISCONNECTED;

            // Only remove if we've reached the retry limit
            if (retryCount >= MAX_RETRIES) {
                // Remove from active connections
                synchronized (workerMapLock) {
                    workerConnections.remove(workerId);
                }
            }
        }

        /**
         * Attempts to reopen a closed connection
         */
        private void reopenConnection() throws IOException {
            synchronized (lockObject) {
                if (state == ConnectionState.CONNECTING) {
                    // Another thread is already trying to connect
                    return;
                }

                state = ConnectionState.CONNECTING;

                try {
                    if (socket != null && !socket.isClosed()) {
                        socket.close();
                    }

                    // Get worker host and port from config
                    String workerHost = config.getProperty("worker.host", "localhost");
                    int workerPort = Integer.parseInt(config.getProperty("worker." + workerId + ".port", 
                                   String.valueOf(Integer.parseInt(config.getProperty("worker.base.port", "8090")) + workerId)));

                    // Connect to the worker
                    Socket newSocket = new Socket(workerHost, workerPort);
                    newSocket.setKeepAlive(true);
                    newSocket.setSoTimeout(15000);  // 15 second timeout

                    // Create output stream first, then flush it before creating input stream
                    ObjectOutputStream newOut = new ObjectOutputStream(newSocket.getOutputStream());
                    newOut.flush();
                    ObjectInputStream newIn = new ObjectInputStream(newSocket.getInputStream());

                    // Connect to the worker
                    this.socket = newSocket;
                    this.out = newOut;
                    this.in = newIn;

                    // Small delay to ensure streams are fully established
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }

                    this.state = ConnectionState.CONNECTED;
                    this.retryCount = 0;

                    // Perform a simple ping/handshake to test the connection
                    try {
                        out.writeObject(new protocol.Request("PING", "ping"));
                        out.flush();
                        Object response = in.readObject();
                        if (response == null) {
                            throw new IOException("Failed handshake with worker");
                        }
                    } catch (ClassNotFoundException e) {
                        throw new IOException("Failed handshake with worker", e);
                    }

                    System.out.println("Successfully reconnected to worker " + workerId);
                } catch (IOException e) {
                    state = ConnectionState.DISCONNECTED;
                    throw e;
                }
            }
        }

        /**
         * Check if circuit is open before attempting connection.
         */
        private boolean isCircuitOpen() {
            Boolean state = circuitBreakers.get(workerId);
            return state != null && state;
        }

        /**
         * Opens the circuit for this worker, preventing further requests.
         */
        private void openCircuit() {
            circuitBreakers.put(workerId, true);
            // Schedule circuit reset after delay
            new Thread(() -> {
                try {
                    Thread.sleep(CIRCUIT_RESET_TIME);
                    circuitBreakers.put(workerId, false);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }).start();
        }
    }

    /**
     * Inner class representing a request to a worker.
     */
    private static class WorkerRequest {
        private final Object request;
        private Object response;
        private boolean processed = false;

        public WorkerRequest(Object request) {
            this.request = request;
        }

        public Object getRequest() {
            return request;
        }

        public Object getResponse() {
            return response;
        }

        public void setResponse(Object response) {
            this.response = response;
        }

        public boolean isProcessed() {
            return processed;
        }

        public void setProcessed(boolean processed) {
            this.processed = processed;
        }
    }
}

package master;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

import enums.ConnectionState;
import mapreduce.MapTask;
import mapreduce.Mapper;
import mapreduce.ReduceTask;
import mapreduce.Reducer;
import protocol.Request;
import protocol.Response;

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

    // Circuit breaker tracking: workerId -> circuit open/closed
    private final Map<Integer, Boolean> circuitBreakers = new HashMap<>();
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
            if (input != null) properties.load(input);
        } catch (IOException e) {
            e.printStackTrace();
        }
        return properties;
    }

    /**
     * Initializes connections to all worker nodes based on configuration.
     */
    private void initializeWorkers() {
        int workerCount = Integer.parseInt(
            config.getProperty("worker.count", String.valueOf(DEFAULT_WORKER_COUNT)));
        int basePort = Integer.parseInt(config.getProperty("worker.base.port", "8090"));

        for (int i = 0; i < workerCount; i++) {
            try {
                String host = config.getProperty("worker.host", "localhost");
                int port = Integer.parseInt(
                    config.getProperty("worker." + i + ".port", String.valueOf(basePort + i)));
                Socket socket = new Socket(host, port);
                WorkerConnection conn = new WorkerConnection(i, socket);
                synchronized (workerMapLock) {
                    workerConnections.put(i, conn);
                }
                Thread t = new Thread(conn);
                t.setName("Worker-" + i + "-Handler");
                t.start();
                System.out.println("Connected to worker " + i + " at " + host + ":" + port);
            } catch (IOException e) {
                System.err.println("Failed to connect to worker " + i + ": " + e.getMessage());
            }
        }
    }

    /**
     * Handles a request by selecting a worker, sending the request, and returning the response.
     */
    public Object processRequest(Object request) {
        synchronized (workerMapLock) {
            if (workerConnections.isEmpty()) {
                return new Response("ERROR", "No workers available", null);
            }
        }

        int workerId = selectWorker(request);
        WorkerConnection worker;

        synchronized (workerMapLock) {
            worker = workerConnections.get(workerId);
            if (worker != null && worker.isCircuitOpen()) {
                System.out.println("Circuit breaker open for worker " + workerId);
                worker = null;
            }
            if (worker == null) {
                try { reconnectToWorker(workerId); }
                catch (IOException e) {
                    System.err.println("Reconnection failed for worker " + workerId + ": " + e.getMessage());
                }
                if ((worker = workerConnections.get(workerId)) == null) {
                    for (WorkerConnection wc : workerConnections.values()) {
                        worker = wc;
                        break;
                    }
                }
            }
        }

        if (worker == null) {
            return new Response("ERROR", "Selected worker unavailable", null);
        }

        try {
            return worker.sendRequest(request);
        } catch (IOException e) {
            synchronized (workerMapLock) {
                workerConnections.remove(workerId);
            }
            if (!workerConnections.isEmpty()) {
                return processRequest(request);
            }
            return new Response("ERROR", "All workers failed", null);
        }
    }

    /**
     * Attempts to reconnect to a worker that has been disconnected.
     */
    private void reconnectToWorker(int workerId) throws IOException {
        // String host = config.getProperty("worker.host", "localhost");
        String host = config.getProperty("worker." + workerId + ".host", config.getProperty("worker.host", "localhost"));
        int basePort = Integer.parseInt(config.getProperty("worker.base.port", "8090"));
        int port = Integer.parseInt(config.getProperty("worker." + workerId + ".port", String.valueOf(basePort + workerId)));
        Socket socket = new Socket(host, port);
        WorkerConnection conn = new WorkerConnection(workerId, socket);
        synchronized (workerMapLock) {
            workerConnections.put(workerId, conn);
        }
        Thread t = new Thread(conn);
        t.setName("Worker-" + workerId + "-Handler");
        t.start();
        System.out.println("Reconnected to worker " + workerId + " at " + host + ":" + port);
    }

    /**
     * Selects a worker based on request type and relevant data for consistent hashing.
     */
    private int selectWorker(Object request) {
        int size = getWorkerCount();
        if (size == 0) return 0;
        if (request instanceof Request) {
            Request req = (Request) request;
            String type = req.getRequestType();
            Object data = req.getData();
            switch (type) {
                case "MAP_TASK":
                    if (data instanceof mapreduce.MapTask) {
                        return Math.abs(((mapreduce.MapTask)data).getTaskId().hashCode() % size);
                    }
                    break;
                case "REDUCE_TASK":
                    if (data instanceof mapreduce.ReduceTask) {
                        return Math.abs(((mapreduce.ReduceTask)data).getTaskId().hashCode() % size);
                    }
                    break;
                case "STORE_OPERATION": {
                    @SuppressWarnings("unchecked")
                    Map<String,Object> m = (Map<String,Object>) data;
                    String key = m.containsKey("storeName") ? (String)m.get("storeName")
                               : m.containsKey("storeId")   ? (String)m.get("storeId")
                               : type;
                    return Math.abs(key.hashCode() % size);
                }
                case "PRODUCT_OPERATION": {
                    @SuppressWarnings("unchecked")
                    Map<String,Object> m = (Map<String,Object>) data;
                    String key = m.containsKey("productId") ? (String)m.get("productId")
                               : m.containsKey("storeId")   ? (String)m.get("storeId")
                               : type;
                    return Math.abs(key.hashCode() % size);
                }
                case "QUERY_OPERATION": {
                    if (data instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String,Object> m = (Map<String,Object>) data;
                        String key = m.containsKey("storeName") ? (String)m.get("storeName")
                                   : m.containsKey("storeId")   ? (String)m.get("storeId")
                                   : type;
                        return Math.abs(key.hashCode() % size);
                    } else if (data instanceof String) {
                        String query = (String) data;
                        String key;
                        if (query.startsWith("GET_STORE_")) {
                            key = query.substring("GET_STORE_".length());
                        } else {
                            key = query;  // e.g. GET_ALL_STORES
                        }
                        return Math.abs(key.hashCode() % size);
                    }
                    break;
                }
            }
            return Math.abs(type.hashCode() % size);
        }
        return ThreadLocalRandom.current().nextInt(size);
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
     * Executes a DISTRIBUTED MapReduce job (like store filtering).
     * It sends Map tasks to all workers, collects intermediate results,
     * shuffles/partitions them, sends Reduce tasks, and combines final results.
     *
     * @param mapper The Mapper implementation (must be Serializable).
     * @param reducer The Reducer implementation (must be Serializable).
     * @return The final aggregated result from the Reducer.
     * @throws RuntimeException if the job fails.
     */
    public Map<String, List<String>> executeDistributedMapReduceJob(
            Mapper mapper,
            Reducer reducer) {
        System.out.println("WorkerHandler starting distributed MR job...");
        List<WorkerConnection> workers; // Get a snapshot of active workers
        synchronized(workerMapLock) {
            workers = new ArrayList<>(workerConnections.values());
            if (workers.isEmpty()) {
                System.err.println("No workers available for MapReduce job.");
                return new HashMap<>();
            }
        }

        final List<MapTaskResult> mapResults = new ArrayList<>();
        final List<Thread> mapThreads = new ArrayList<>();
        final Object mapLock = new Object();
        final Map<String, List<String>> allMapOutputs = new HashMap<>(); // Collect all intermediate KV pairs

        // 1. Send Map Task to each worker
        System.out.println("Sending Map tasks to " + workers.size() + " workers.");
        for (WorkerConnection worker : workers) {
            final MapTaskResult result = new MapTaskResult();
            mapResults.add(result);
            // Make worker final for lambda access
            final WorkerConnection currentWorker = worker; 
            
            Thread mapThread = new Thread(() -> {
                try {
                    // Create a MapTask - worker executes mapper.map() on local data
                    MapTask task = new MapTask(
                        "map-job-" + System.nanoTime() + "-w" + currentWorker.workerId, // Use final variable
                        new HashMap<>(), // Empty input data map
                        mapper
                    );
                    Request mapRequest = new Request("MAP_TASK", task);
                    // Use final variable for sendRequest call
                    Response response = (Response) currentWorker.sendRequest(mapRequest);

                    if (response != null && "OK".equals(response.getStatus()) && response.getData() instanceof Map) {
                         @SuppressWarnings("unchecked")
                         Map<String, List<String>> mapOutput = (Map<String, List<String>>) response.getData();
                         result.setResult(mapOutput);
                         // Use final variable for logging
                         System.out.println("Worker " + currentWorker.workerId + " Map task completed.");
                    } else {
                        // Use final variable for error message
                        throw new IOException("Map task failed or returned invalid data from worker " + currentWorker.workerId + ": " + (response != null ? response.getMessage() : "No response"));
                    }
                } catch (Exception e) {
                    // Use final variable for error message
                    System.err.println("Map task failed for worker " + currentWorker.workerId + ": " + e.getMessage());
                    result.setError(e);
                } finally {
                    synchronized(mapLock) {
                        result.setCompleted(true);
                        mapLock.notify(); // Notify completion
                    }
                }
            });
            mapThreads.add(mapThread);
            mapThread.start();
        }

        // Wait for all Map tasks to complete
        int completedMapTasks = 0;
        while (completedMapTasks < workers.size()) {
            synchronized(mapLock) {
                 completedMapTasks = 0;
                 boolean allDone = true;
                 for(MapTaskResult r : mapResults) {
                    if (r.isCompleted()) {
                         completedMapTasks++;
                         if (r.getError() != null) {
                            // Handle or rethrow error - simple approach: fail fast
                            throw new RuntimeException("Map phase failed: " + r.getError().getMessage(), r.getError());
                         }
                    } else {
                         allDone = false;
                    }
                 }
                 if (!allDone) {
                    try { mapLock.wait(5000); } // Wait with timeout
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException("Map phase interrupted", e); }
                 }
            }
        }
        System.out.println("All Map tasks completed.");

        // Combine all map outputs
        for (MapTaskResult r : mapResults) {
            if (r.getResult() != null) {
                r.getResult().forEach((key, values) -> 
                    allMapOutputs.computeIfAbsent(key, k -> new ArrayList<>()).addAll(values)
                );
            }
        }

        // 2. Shuffle/Partition for Reduce - Simple: send all data for a key to one reducer task
        final List<ReduceTaskResult> reduceResults = new ArrayList<>();
        final List<Thread> reduceThreads = new ArrayList<>();
        final Object reduceLock = new Object();
        final Map<String, List<String>> finalResult = new HashMap<>();

        // For simplicity, run one Reduce task on one worker (worker 0 if available)
        System.out.println("Sending Reduce task(s)...");
        WorkerConnection reduceWorker = null;
        synchronized(workerMapLock) {
             if (!workerConnections.isEmpty()) {
                reduceWorker = workerConnections.get(0); // Assign to worker 0
             }
        }

        if (reduceWorker == null) {
            throw new RuntimeException("No worker available to run Reduce task");
        }

        final ReduceTaskResult result = new ReduceTaskResult();
        reduceResults.add(result);
        // Make worker final for lambda access
        final WorkerConnection selectedReduceWorker = reduceWorker; 

        Thread reduceThread = new Thread(() -> {
            try {
                 // Create ReduceTask with intermediate data and reducer (Correct order)
                 ReduceTask task = new ReduceTask(
                     "reduce-job-" + System.nanoTime(), 
                     allMapOutputs, // Intermediate data
                     reducer        // Reducer implementation
                 );
                 Request reduceRequest = new Request("REDUCE_TASK", task);
                 Response response = (Response) selectedReduceWorker.sendRequest(reduceRequest);

                 if (response != null && "OK".equals(response.getStatus()) && response.getData() instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, List<String>> reduceOutput = (Map<String, List<String>>) response.getData();
                    result.setResult(reduceOutput);
                    System.out.println("Worker " + selectedReduceWorker.workerId + " Reduce task completed.");
                 } else {
                    throw new IOException("Reduce task failed or returned invalid data: " + (response != null ? response.getMessage() : "No response"));
                 }
            } catch (Exception e) {
                System.err.println("Reduce task failed for worker " + selectedReduceWorker.workerId + ": " + e.getMessage());
                result.setError(e);
            } finally {
                 synchronized(reduceLock) {
                     result.setCompleted(true);
                     reduceLock.notify();
                 }
            }
        });
        reduceThreads.add(reduceThread);
        reduceThread.start();
        
        // Wait for Reduce task(s) to complete (only one in this simple version)
        int completedReduceTasks = 0;
        while (completedReduceTasks < 1) {
            synchronized(reduceLock) {
                completedReduceTasks = 0;
                boolean allDone = true;
                for(ReduceTaskResult r : reduceResults) {
                   if (r.isCompleted()) {
                        completedReduceTasks++;
                        if (r.getError() != null) {
                           throw new RuntimeException("Reduce phase failed: " + r.getError().getMessage(), r.getError());
                        }
                   } else {
                        allDone = false;
                   }
                }
                if (!allDone) {
                   try { reduceLock.wait(5000); } 
                   catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException("Reduce phase interrupted", e); }
                }
            }
        }
        System.out.println("All Reduce tasks completed.");

        // Combine final results (only one result in this simple version)
        for (ReduceTaskResult r : reduceResults) {
             if (r.getResult() != null) {
                 finalResult.putAll(r.getResult());
             }
        }

        System.out.println("WorkerHandler finished distributed MR job.");
        return finalResult;
    }

    /**
     * Handles manager aggregation queries by broadcasting to all workers and combining results.
     */
    public Response handleAggregateQuery(Request aggregateRequest) {
         List<WorkerConnection> workers;
         synchronized(workerMapLock) {
            workers = new ArrayList<>(workerConnections.values());
            if (workers.isEmpty()) {
                 return new Response("ERROR", "No workers available for aggregation query", null);
            }
         }

         final List<Response> responses = new ArrayList<>();
         final List<Thread> queryThreads = new ArrayList<>();
         final Object queryLock = new Object();
         final List<Exception> errors = new ArrayList<>();

         System.out.println("Broadcasting aggregation query [" + aggregateRequest.getRequestType() + "] to " + workers.size() + " workers.");

         // Send query to all workers concurrently
         for (WorkerConnection worker : workers) {
             Thread queryThread = new Thread(() -> {
                 Response response = null;
                 Exception error = null;
                 try {
                    // Send the original request to the worker
                    response = (Response) worker.sendRequest(aggregateRequest);
                 } catch (IOException e) {
                     System.err.println("Error sending aggregation query to worker " + worker.workerId + ": " + e.getMessage());
                     error = e;
                     // Optionally mark worker as failed/open circuit breaker
                 } finally {
                     synchronized(queryLock) {
                         if (response != null) responses.add(response);
                         if (error != null) errors.add(error);
                         queryLock.notify();
                     }
                 }
             });
             queryThreads.add(queryThread);
             queryThread.start();
         }

         // Wait for all responses (or errors)
         int expectedResponses = workers.size();
         while(responses.size() + errors.size() < expectedResponses) {
            synchronized(queryLock) {
                 if (responses.size() + errors.size() < expectedResponses) {
                     try { queryLock.wait(5000); } // Wait with timeout
                     catch (InterruptedException e) { Thread.currentThread().interrupt(); return new Response("ERROR", "Aggregation query interrupted", null); }
                 }
            }
         }

         System.out.println("Received " + responses.size() + " responses and " + errors.size() + " errors from workers for aggregation query.");

         // Aggregate results (simple example: combine maps)
         // This needs specific logic based on the query type (product sales vs store sales)
         Map<String, Object> aggregatedData = new HashMap<>();
         // Use array to make it effectively final for lambda
         final double[] totalValueArr = {0.0};

         for (Response res : responses) {
             if ("OK".equals(res.getStatus()) && res.getData() instanceof Map) {
                  @SuppressWarnings("unchecked")
                  Map<String, Object> partialData = (Map<String, Object>) res.getData();
                  // Specific aggregation logic depends on expected response structure
                  partialData.forEach((key, value) -> {
                      if (value instanceof Number) {
                          double numValue = ((Number) value).doubleValue();
                          if (key.equals("total")) { // Special handling for total
                              totalValueArr[0] += numValue; // Modify array element
                          } else {
                              // aggregatedData is accessed sequentially here, so direct put is okay
                              aggregatedData.put(key, ((Number)aggregatedData.getOrDefault(key, 0.0)).doubleValue() + numValue);
                          }
                      }
                      // Handle other types if necessary
                  });
             } else {
                  System.err.println("Worker returned non-OK status or invalid data for aggregation: " + res.getMessage());
             }
         }
         
         // Add the overall total if calculated
         if (totalValueArr[0] > 0 || aggregatedData.containsKey("total")) { // Check if total was aggregated
            aggregatedData.put("total", totalValueArr[0]); // Use value from array
         }

         // Check if any worker failed
         if (!errors.isEmpty()) {
              // Return partial success with aggregated data and error message
              return new Response("PARTIAL_ERROR", "Aggregation completed with some worker failures", aggregatedData);
         } else {
              return new Response("OK", "Aggregation successful", aggregatedData);
         }
    }

    /**
     * Helper to track the result of a map task.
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
     * Helper to track the result of a reduce task.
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
     * Represents a single worker connection and its processing thread.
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
        private final List<WorkerRequest> requestQueue = new ArrayList<>();
        private final Object queueLock = new Object();

        public WorkerConnection(int workerId, Socket socket) throws IOException {
            this.workerId = workerId;
            this.socket = socket;
            this.out = new ObjectOutputStream(socket.getOutputStream());
            this.out.flush();
            this.in = new ObjectInputStream(socket.getInputStream());
        }

        @Override
        public void run() {
            try {
                while (!Thread.currentThread().isInterrupted() && !socket.isClosed()) {
                    WorkerRequest req;
                    synchronized (queueLock) {
                        while (requestQueue.isEmpty()) queueLock.wait();
                        req = requestQueue.remove(0);
                    }
                    if (req != null) processQueuedRequest(req);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                System.err.println("Error in worker connection " + workerId + ": " + e.getMessage());
                closeConnection();
            }
        }

        public Object sendRequest(Object request) throws IOException {
            if (isCircuitOpen()) throw new IOException("Circuit breaker open for worker " + workerId);
            if (state == ConnectionState.DISCONNECTED) reopenConnection();

            WorkerRequest wr = new WorkerRequest(request);
            synchronized (queueLock) {
                requestQueue.add(wr);
                queueLock.notify();
            }
            synchronized (wr) {
                long start = System.currentTimeMillis(), timeout = 10000;
                try {
                    while (!wr.isProcessed() && timeout > 0) {
                        wr.wait(timeout);
                        timeout = 10000 - (System.currentTimeMillis() - start);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for response", ie);
                }
                if (!wr.isProcessed()) throw new IOException("Request timeout");
                return wr.getResponse();
            }
        }

        private void processQueuedRequest(WorkerRequest request) throws IOException {
            synchronized (lockObject) {
                try {
                    out.writeObject(request.getRequest());
                    out.flush();
                    retryCount = 0;
                    Object resp = in.readObject();
                    request.setResponse(resp);
                } catch (ClassNotFoundException e) {
                    request.setResponse(new Response("ERROR","Invalid response",null));
                } catch (IOException e) {
                    if (retryCount++ < MAX_RETRIES) {
                        try { Thread.sleep((long)(1000*Math.pow(2, retryCount-1))); }
                        catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                        processQueuedRequest(request);
                        return;
                    }
                    openCircuit();
                    closeConnection();
                    throw e;
                } finally {
                    synchronized (request) {
                        request.setProcessed(true);
                        request.notify();
                    }
                }
            }
        }

        private void closeConnection() {
            try { if (socket!=null && !socket.isClosed()) socket.close(); }
            catch (IOException ignore) {}
            state = ConnectionState.DISCONNECTED;
            if (retryCount >= MAX_RETRIES) {
                synchronized (workerMapLock) {
                    workerConnections.remove(workerId);
                }
            }
        }

        private void reopenConnection() throws IOException {
            synchronized (lockObject) {
                if (state == ConnectionState.CONNECTING) return;
                state = ConnectionState.CONNECTING;
                closeConnection();
                String host = config.getProperty("worker.host","localhost");
                int basePort = Integer.parseInt(config.getProperty("worker.base.port","8090"));
                int port = Integer.parseInt(
                    config.getProperty("worker."+workerId+".port",String.valueOf(basePort+workerId)));
                Socket newSocket = new Socket(host, port);
                newSocket.setKeepAlive(true);
                newSocket.setTcpNoDelay(true);
                out = new ObjectOutputStream(newSocket.getOutputStream());
                out.flush();
                in  = new ObjectInputStream(newSocket.getInputStream());
                this.socket = newSocket;
                
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while reopening connection", e);
                }
                
                out.writeObject(new Request("PING","ping"));
                out.flush();
                
                Object hr;
                try {
                    hr = in.readObject();
                } catch (ClassNotFoundException e) {
                    throw new IOException("Invalid handshake response", e);
                }
                
                if (hr == null) throw new IOException("Handshake failed");
                state = ConnectionState.CONNECTED;
                retryCount = 0;
                System.out.println("Reconnected worker " + workerId);
            }
        }

        private boolean isCircuitOpen() {
            return circuitBreakers.getOrDefault(workerId, false);
        }

        private void openCircuit() {
            circuitBreakers.put(workerId, true);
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

    private static class WorkerRequest {
        private final Object request;
        private Object response;
        private boolean processed;

        public WorkerRequest(Object request) {
            this.request = request;
        }
        public Object getRequest() { return request; }
        public Object getResponse() { return response; }
        public void setResponse(Object response) { this.response = response; }
        public boolean isProcessed() { return processed; }
        public void setProcessed(boolean p) { this.processed = p; }
    }
}

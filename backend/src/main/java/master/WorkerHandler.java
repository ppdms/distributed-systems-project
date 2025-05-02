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
import mapreduce.Mapper;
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
        String host = config.getProperty("worker.host", "localhost");
        int basePort = Integer.parseInt(config.getProperty("worker.base.port", "8090"));
        int port = Integer.parseInt(
            config.getProperty("worker." + workerId + ".port", String.valueOf(basePort + workerId)));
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
                        String mapTaskId = "map-" + taskId;
                        mapreduce.MapTask mapTask = new mapreduce.MapTask(mapTaskId, partition, mapper);
                        protocol.Request request = new protocol.Request("MAP_TASK", mapTask);
                        protocol.Response response = (protocol.Response) processRequest(request);

                        synchronized (mapLock) {
                            if ("OK".equals(response.getStatus())) {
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
                boolean allDone;
                do {
                    allDone = true;
                    for (MapTaskResult r : mapResults) {
                        if (!r.isCompleted()) {
                            allDone = false;
                            break;
                        }
                    }
                    if (!allDone) {
                        mapLock.wait(1000);
                    }
                } while (!allDone);

                // Collect and check errors
                for (MapTaskResult r : mapResults) {
                    if (r.getError() != null) throw r.getError();
                    mapOutputs.add(r.getResult());
                }
            }

            // Step 2: Shuffle
            Map<String, List<String>> shuffled = new HashMap<>();
            for (Map<String, List<String>> out : mapOutputs) {
                for (Map.Entry<String, List<String>> e : out.entrySet()) {
                    shuffled.computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                            .addAll(e.getValue());
                }
            }

            // Step 3: Partition for reduce
            int reducers = Math.min(getWorkerCount(), 10);
            List<Map<String, List<String>>> reducePartitions = partitionForReduce(shuffled, reducers);

            // Step 4: Execute reduce tasks
            final List<Map<String, List<String>>> reduceOutputs = new ArrayList<>();
            final List<Thread> reduceThreads = new ArrayList<>();
            final List<ReduceTaskResult> reduceResults = new ArrayList<>();
            final Object reduceLock = new Object();

            for (int i = 0; i < reducePartitions.size(); i++) {
                final int taskId = i;
                final Map<String, List<String>> part = reducePartitions.get(i);
                final ReduceTaskResult result = new ReduceTaskResult();
                reduceResults.add(result);

                Thread t = new Thread(() -> {
                    try {
                        String reduceTaskId = "reduce-" + taskId;
                        mapreduce.ReduceTask reduceTask = new mapreduce.ReduceTask(reduceTaskId, part, reducer);
                        protocol.Request request = new protocol.Request("REDUCE_TASK", reduceTask);
                        protocol.Response response = (protocol.Response) processRequest(request);

                        synchronized (reduceLock) {
                            if ("OK".equals(response.getStatus())) {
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

                t.setName("ReduceTask-" + taskId);
                t.start();
                reduceThreads.add(t);
            }

            // Wait for all reduce tasks
            synchronized (reduceLock) {
                boolean allDone;
                do {
                    allDone = true;
                    for (ReduceTaskResult r : reduceResults) {
                        if (!r.isCompleted()) {
                            allDone = false;
                            break;
                        }
                    }
                    if (!allDone) reduceLock.wait(1000);
                } while (!allDone);

                for (ReduceTaskResult r : reduceResults) {
                    if (r.getError() != null) throw r.getError();
                    reduceOutputs.add(r.getResult());
                }
            }

            // Step 5: Merge final results
            Map<String, List<String>> finalMap = new HashMap<>();
            for (Map<String, List<String>> out : reduceOutputs) {
                finalMap.putAll(out);
            }

            // Cleanup threads
            mapThreads.forEach(t -> { if (t.isAlive()) t.interrupt(); });
            reduceThreads.forEach(t -> { if (t.isAlive()) t.interrupt(); });

            return finalMap;

        } catch (Exception e) {
            e.printStackTrace();
            return new HashMap<>();
        }
    }

    /**
     * Helper to partition data for reduce tasks.
     */
    private List<Map<String,List<String>>> partitionForReduce(
        Map<String,List<String>> data, int count) {
        List<Map<String,List<String>>> parts = new ArrayList<>();
        for (int i = 0; i < count; i++) parts.add(new HashMap<>());
        int idx = 0;
        for (String k : data.keySet()) {
            parts.get(idx++ % count).put(k, data.get(k));
        }
        return parts;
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

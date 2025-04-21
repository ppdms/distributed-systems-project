package master;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.*;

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
        }

        if (worker == null) {
            return new protocol.Response("ERROR", "Selected worker unavailable", null);
        }

        try {
            return worker.sendRequest(request);
        } catch (IOException e) {
            // If there's an error with this worker, try another one
            workerConnections.remove(workerId);
            if (!workerConnections.isEmpty()) {
                return processRequest(request);
            } else {
                return new protocol.Response("ERROR", "All workers failed", null);
            }
        }
    }

    /**
     * Selects a worker for processing a request using a simple hashing algorithm.
     * For MapReduce tasks, it distributes map tasks to all workers.
     */
    private int selectWorker(Object request) {
        int workerSize;
        synchronized (workerMapLock) {
            workerSize = workerConnections.size();
        }

        if (workerSize == 0) return 0;

        if (request instanceof protocol.Request) {
            protocol.Request req = (protocol.Request) request;

            // For MapReduce tasks, use a specialized selection strategy
            if (req.getRequestType().equals("MAPREDUCE_TASK")) {
                // Logic for distributing MapReduce tasks
                return 0;  // Placeholder - actual implementation would be more complex
            }

            // Use a simple hash-based selection for other tasks
            return Math.abs(req.getRequestType().hashCode() % workerSize);
        }

        // Default to timing-based selection
        return (int)(System.nanoTime() % workerSize);
    }

    /**
     * Inner class representing a connection to a worker.
     */
    private class WorkerConnection implements Runnable {
        private final int workerId;
        private final Socket socket;
        private ObjectOutputStream out;
        private ObjectInputStream in;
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

                    // Wait for the response
                    Object response = in.readObject();

                    // Stores the received response in the WorkerRequest wrapper object
                    request.setResponse(response);
                } catch (ClassNotFoundException e) {
                    request.setResponse(new protocol.Response("ERROR", "Invalid response type", null));
                } catch (IOException e) {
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

            // Remove from active connections
            synchronized (workerMapLock) {
                workerConnections.remove(workerId);
            }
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

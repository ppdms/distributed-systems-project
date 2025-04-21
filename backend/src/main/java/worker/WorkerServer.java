package worker;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * WorkerServer represents a worker node in the distributed system.
 * It listens for tasks from the Master server, processes them,
 * and returns results. Each worker can handle multiple tasks concurrently.
 */
public class WorkerServer {
    private static final int DEFAULT_PORT = 8090;  // Default worker port if config fails
    private final int port;  // Port loaded from configuration

    /**
     * Constructor that loads port from configuration.
     * If no worker ID is provided, defaults to worker 0.
     */
    public WorkerServer() {
        this(0);  // Default to first worker
    }

    /**
     * Constructor that loads port from configuration based on worker ID.
     */
    public WorkerServer(int workerId) {
        // Load port from configuration file
        this.port = loadPortFromConfig(workerId);
    }

    /**
     * Loads the port number from the configuration file.
     * Falls back to default port + workerId if the configuration cannot be loaded.
     * 
     * @return The port number to use for the worker
     */
    private int loadPortFromConfig(int workerId) {
        Properties properties = new Properties();

        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")) {
            if (input == null) {
                System.out.println("Warning: config.properties not found, using default port: " + (DEFAULT_PORT + workerId));
                return DEFAULT_PORT + workerId;
            }

            properties.load(input);
            String portKey = "worker." + workerId + ".port";

            // Try to get specific worker port first, fall back to base worker port + ID
            if (properties.containsKey(portKey)) {
                return Integer.parseInt(properties.getProperty(portKey));
            } else {
                int basePort = Integer.parseInt(properties.getProperty("worker.base.port", String.valueOf(DEFAULT_PORT)));
                return basePort + workerId;
            }
        } catch (IOException | NumberFormatException e) {
            System.out.println("Warning: Error loading configuration, using default port: " + (DEFAULT_PORT + workerId));
            e.printStackTrace();
            return DEFAULT_PORT + workerId;
        }
    }

    /**
     * Starts the worker server, listening for incoming task requests.
     * For each incoming connection, creates a new thread to handle the task.
     * This method runs indefinitely until an exception occurs.
     */
    public void start() {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Worker is running on port: " + port);

            // Continuously accept and process task requests
            while (true) {
                // Wait for a connection from the Master
                Socket clientSocket = serverSocket.accept();

                // Create a new thread to handle this task
                new Thread(new WorkerTask(clientSocket)).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * Inner class that handles individual task processing.
     * Each task runs in its own thread, allowing the worker to handle
     * multiple tasks concurrently.
     */
    private class WorkerTask implements Runnable {
        private Socket clientSocket;

        /**
         * Constructor initializes the task with a socket connection.
         */
        public WorkerTask(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        /**
         * The main execution method that handles a single task.
         * It reads the task from the input stream, processes it,
         * and writes the result to the output stream.
         */
        @Override
        public void run() {
            try (
                // Create streams for object serialization
                ObjectInputStream in = new ObjectInputStream(clientSocket.getInputStream());
                ObjectOutputStream out = new ObjectOutputStream(clientSocket.getOutputStream())
            ) {
                // Read the serialized task object from the Master
                Object task = in.readObject();
                 
                // Process the task received from the Master and perform the task (map/reduce) and send back the result
                Object result = processTask(task);

                // Send the result back to the Master
                out.writeObject(result);
                out.flush();
            } catch (IOException | ClassNotFoundException e) {
                // Handle exceptions such as connection problems or serialization issues
                e.printStackTrace();
            } finally {
                // Ensure the socket is closed when done
                try {
                    clientSocket.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        /**
         * Performs the actual processing of the task.
         * This is where the business logic for handling different types of tasks
         * would be implemented (e.g., database operations, calculations).
         * 
         * @param task The task object to process
         * @return The result of processing the task
         */
        private Object processTask(Object task) {
            // Implement the logic to process the task
            return null; // Placeholder for the actual result
        }
    }

    /**
     * Main entry point for running a worker server.
     */
    public static void main(String[] args) {
        int workerId = 0;
        WorkerServer worker0 = new WorkerServer(workerId);
        worker0.start();

        WorkerServer worker1 = new WorkerServer(workerId + 1);
        worker1.start();

        WorkerServer worker2 = new WorkerServer(workerId + 2);
        worker2.start();

        WorkerServer worker3 = new WorkerServer(workerId + 3);
        worker3.start();

        WorkerServer worker4 = new WorkerServer(workerId + 4);
        worker4.start();
    }
}

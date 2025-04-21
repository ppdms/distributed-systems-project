import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

public class MasterServer {
    private static final int PORT = 8080;  // Define the port for the Master server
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
            serverSocket = new ServerSocket(PORT);
            System.out.println("Master server is running on port " + PORT);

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

    public static void main(String[] args) {
        MasterServer master = new MasterServer();
        master.start();  // Start the Master server
    }
}

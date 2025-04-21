import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Master {
    private static final int PORT = 12345; // Define the port for the Master server
    private final ExecutorService clientPool;
    private final WorkerHandler workerHandler;

    public Master() {
        clientPool = Executors.newFixedThreadPool(10); // Create a thread pool for handling clients
        workerHandler = new WorkerHandler(); // Initialize the WorkerHandler
    }

    public void start() {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("Master server is running on port " + PORT);
            while (true) {
                Socket clientSocket = serverSocket.accept(); // Accept client connections
                clientPool.execute(new ClientHandler(clientSocket, workerHandler)); // Handle client in a new thread
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void main(String[] args) {
        Master master = new Master(); // Create an instance of Master
        master.start(); // Start the Master server
    }
}

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class WorkerServer {
    private int port;

    public WorkerServer(int port) {
        this.port = port;
    }

    public void start() {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Worker server started on port: " + port);
            while (true) {
                Socket clientSocket = serverSocket.accept();
                new Thread(new Worker(clientSocket)).start();
            }
        } catch (IOException e) {
            System.err.println("Error starting Worker server: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        int port = 12345; // Example port number
        WorkerServer workerServer = new WorkerServer(port);
        workerServer.start();
    }
}

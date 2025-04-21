package worker;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;

public class Worker {
    private int port;

    public Worker(int port) {
        this.port = port;
    }

    public void start() {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Worker is running on port: " + port);
            while (true) {
                Socket clientSocket = serverSocket.accept();
                new Thread(new WorkerTask(clientSocket)).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private class WorkerTask implements Runnable {
        private Socket clientSocket;

        public WorkerTask(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        @Override
        public void run() {
            try (ObjectInputStream in = new ObjectInputStream(clientSocket.getInputStream());
                 ObjectOutputStream out = new ObjectOutputStream(clientSocket.getOutputStream())) {
                 
                // Process the task received from the Master
                Object task = in.readObject();
                // Perform the task (map/reduce) and send back the result
                Object result = processTask(task);
                out.writeObject(result);
            } catch (IOException | ClassNotFoundException e) {
                e.printStackTrace();
            } finally {
                try {
                    clientSocket.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        private Object processTask(Object task) {
            // Implement the logic to process the task
            return null; // Placeholder for the actual result
        }
    }

    public static void main(String[] args) {
        int port = 12345; // Example port number
        Worker worker = new Worker(port);
        worker.start();
    }
}

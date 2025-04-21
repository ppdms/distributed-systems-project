package master;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

/**
 * WorkerHandler manages the connection and communication with a specific worker node.
 * It runs in its own thread and maintains a persistent connection with the worker,
 * processing requests and forwarding them to the appropriate worker.
 */
public class WorkerHandler implements Runnable {
    private Socket socket;  // Connection to the worker node
    private ObjectOutputStream out;  // Stream for sending objects to the worker
    private ObjectInputStream in;  // Stream for receiving objects from the worker

    /**
     * Constructor that initializes the handler with a socket connection to a worker.
     */
    public WorkerHandler(Socket socket) {
        this.socket = socket;
    }

    /**
     * The main execution method that handles communication with the worker.
     * It continuously listens for requests from either the master or the worker,
     * processes them, and sends back responses.
     */
    @Override
    public void run() {
        try {
            // Initialize the object streams for serialized communication
            out = new ObjectOutputStream(socket.getOutputStream());
            in = new ObjectInputStream(socket.getInputStream());

            // Continuously process communication with the worker
            while (true) {
                // Read serialized request object
                Object request = in.readObject();

                // Process the request and communicate with the worker
                Object response = processRequest(request);

                // Send response back
                out.writeObject(response);
                out.flush();
            }
        } catch (IOException | ClassNotFoundException e) {
            // Handle connection or deserialization errors
            e.printStackTrace();
        } finally {
            // Ensure socket is closed when the connection terminates
            try {
                socket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * Processes requests received from either the master or the worker.
     * This method contains the logic for handling different types of requests
     * and coordinating with the appropriate components.
     * 
     * @param request The object representing the request
     * @return An object representing the response to the request
     */
    private Object processRequest(Object request) {
        // Logic to process the request and interact with the worker
        return null; // Placeholder for actual response
    }
}

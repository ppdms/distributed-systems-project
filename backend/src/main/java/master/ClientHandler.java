package master;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

/**
 * ClientHandler processes individual client connections in separate threads.
 * It acts as an intermediary between connected clients and the Master server.
 */
public class ClientHandler implements Runnable {
    private Socket clientSocket;
    private MasterServer master;

    /**
     * Constructor initializes the handler with client socket and reference to master server
     */
    public ClientHandler(Socket socket, MasterServer master) {
        this.clientSocket = socket;
        this.master = master;
    }

    /**
     * The main execution method that handles the client communication loop
     */
    @Override
    public void run() {
        try (
            // Create streams for object serialization communication
            ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream());
            ObjectInputStream input = new ObjectInputStream(clientSocket.getInputStream())
        ) {
            try {
                // Read serialized request object from client
                Object request = input.readObject();
                if (request == null) {
                    return;
                }

                // Forward request to Master for processing and get response
                Object response = master.processRequest(request);

                // Send response back to client
                output.writeObject(response);
                output.flush();
            } catch (java.io.EOFException e) {
                // This is expected when client closes connection after getting response
                System.out.println("Client closed connection");
            }
        } catch (IOException | ClassNotFoundException e) {
            // Log any errors that occur during communication
            e.printStackTrace();
        } finally {
            // Ensure socket is closed on exit
            try {
                clientSocket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }
}

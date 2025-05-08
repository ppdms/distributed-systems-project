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
            ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream());
            ObjectInputStream input  = new ObjectInputStream(clientSocket.getInputStream())
        ) {
            // Keep reading until client closes
            while (true) {
                Object request;
                try {
                    request = input.readObject();
                } catch (java.io.EOFException e) {
                    // Client closed cleanly
                    System.out.println("Client closed connection");
                    break;
                }
                if (request == null) {
                    break;
                }

                // Process the request and get the response
                Object response = master.processRequest(request);
                output.writeObject(response);
                output.flush();
            }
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
}

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class DummyClient {
    private static final String SERVER_ADDRESS = "localhost"; // Change to your server address
    private static final int SERVER_PORT = 12345; // Change to your server port

    public static void main(String[] args) {
        try (Socket socket = new Socket(SERVER_ADDRESS, SERVER_PORT);
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {

            // Example of sending a request to the server
            String request = "GET_STORES"; // Replace with actual request
            out.println(request);

            // Read the response from the server
            String response;
            while ((response = in.readLine()) != null) {
                System.out.println("Server response: " + response);
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}

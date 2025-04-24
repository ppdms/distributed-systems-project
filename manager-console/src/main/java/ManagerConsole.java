package main.java;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;

/*
 * ManagerConsole is a command-line interface for managing food delivery stores.
 * It allows the user(manager) to add/remove stores and products, and view sales.
 */
public class ManagerConsole {
    private static final String MASTER_ADDRESS = "localhost";  // Master server address
    private static final int MASTER_PORT = 8080;  // Master server port

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        String command;

        System.out.println("Welcome to the Food Delivery Manager Console");

        while (true) {
            System.out.println("Please enter a command (add_store, remove_store, add_product, remove_product, view_sales, exit):");
            command = scanner.nextLine();

            switch (command) {
                case "add_store":
                    addStore(scanner);
                    break;
                case "remove_store":
                    removeStore(scanner);
                    break;
                case "add_product":
                    addProduct(scanner);
                    break;
                case "remove_product":
                    removeProduct(scanner);
                    break;
                case "view_sales":
                    viewSales(scanner);
                    break;
                case "exit":
                    System.out.println("Exiting the Manager Console.");
                    scanner.close();
                    return;
                default:
                    System.out.println("Invalid command. Please try again.");
            }
        }
    }

    private static void addStore(Scanner scanner) {
        try {
            // Create socket connection to the master server
            Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

            // Prompt user for store details
            System.out.println("Choose a store name:");
            String storeName = scanner.nextLine();

            System.out.println("Choose a latitude:");
            double latitude = Double.parseDouble(scanner.nextLine());

            System.out.println("Choose a longitude:");
            double longitude = Double.parseDouble(scanner.nextLine());

            System.out.println("Choose a food category:");
            String foodCategory = scanner.nextLine();

            System.out.println("Choose a store logo:");
            String storeLogo = scanner.nextLine();

            // Create store object
            models.Store store = new models.Store(storeName, latitude, longitude, foodCategory, 0, 0, storeLogo, new ArrayList<>(), 0.0);

            // Create request to add store
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "ADD");
            operationData.put("storeName", storeName);
            operationData.put("store", store);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);

            // Send request to master server
            out.writeObject(request);

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());

            socket.close();
        } catch (Exception e) {
            System.out.println("Error adding store: " + e.getMessage());
        }
    }

    private static void removeStore(Scanner scanner) {
        // Implementation for removing a store
        System.out.println("Removing a store...");
        // Logic to connect to Master and remove store
    }

    private static void addProduct(Scanner scanner) {
        // Implementation for adding a product
        System.out.println("Adding a product...");
        // Logic to connect to Master and send product data
    }

    private static void removeProduct(Scanner scanner) {
        // Implementation for removing a product
        System.out.println("Removing a product...");
        // Logic to connect to Master and remove product
    }

    private static void viewSales(Scanner scanner) {
        // Implementation for viewing sales
        System.out.println("Viewing sales...");
        // Logic to connect to Master and retrieve sales data
    }
}

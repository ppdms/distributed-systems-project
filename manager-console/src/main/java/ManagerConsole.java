package main.java;

import java.util.Scanner;

public class ManagerConsole {
    private static final String MASTER_ADDRESS = "localhost"; // Master server address
    private static final int MASTER_PORT = 12345; // Master server port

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
        // Implementation for adding a store
        System.out.println("Adding a store...");
        // Logic to connect to Master and send store data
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

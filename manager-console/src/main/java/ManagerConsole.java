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

        System.out.println("\nWelcome to the Food Delivery Manager Console");

        while (true) {
            System.out.println("\nPlease enter a command (add_store, update_store, remove_store, add_product, remove_product, view_sales, exit): ");
            command = scanner.nextLine();

            switch (command) {
                case "add_store":
                    System.out.println("Choose a store type (json or manual): ");
                    String storeType = scanner.nextLine();
                    if (storeType.equalsIgnoreCase("json")) {
                        addStoreJson(scanner);
                    } else if (storeType.equalsIgnoreCase("manual")) {
                        addStore(scanner);
                    } else {
                        System.out.println("Invalid store type. Please choose 'json' or 'manual'.");
                    }
                    break;
                case "update_store":
                    updateStore(scanner);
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

    /*
     * Adds a new store to the system.
     * Prompts the user for store details and sends them to the master server.
     */
    private static void addStore(Scanner scanner) {
        try {
            // Create socket connection to the master server
            Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

            // Prompt user for store details
            System.out.println("Choose a store name: ");
            String storeName = scanner.nextLine();

            System.out.println("Choose a latitude: ");
            double latitude = Double.parseDouble(scanner.nextLine());

            System.out.println("Choose a longitude: ");
            double longitude = Double.parseDouble(scanner.nextLine());

            System.out.println("Choose a food category: ");
            String foodCategory = scanner.nextLine();

            System.out.println("Choose a store logo: ");
            String storeLogo = scanner.nextLine();
            System.out.println("");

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

    /*
     * Adds a new store from a JSON file.
     * Prompts the user for the JSON filename and loads the store data.
     */
    private static void addStoreJson(Scanner scanner) {
        try {
            // Prompt user for JSON filename
            System.out.println("Enter the JSON filename (without path, e.g. 'new_store.json'): ");
            String filename = scanner.nextLine().trim();

            // Construct the full file path
            String filePath = System.getProperty("user.dir") + "/sample-data/stores/" + filename;

            System.out.println("Loading store from: " + filePath);

            // Load the store from the JSON file
            models.Store store = utils.DataLoader.loadStoreFromFile(filePath);

            if (store == null) {
                System.out.println("Failed to load store from file.");
                return;
            }

            System.out.println("Store loaded successfully: " + store.getStoreName());
            System.out.println("Products loaded: " + (store.getProducts() != null ? store.getProducts().size() : 0));

            // Create socket connection to the master server
            Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

            // Create request to add store
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "ADD");
            operationData.put("storeName", store.getStoreName());
            operationData.put("store", store);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);

            // Send request to master server
            out.writeObject(request);

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());

            socket.close();
        } catch (java.io.FileNotFoundException e) {
            System.out.println("Error: JSON file not found. Make sure the file exists in the sample-data/stores directory.");
        } catch (IOException e) {
            System.out.println("Error reading JSON file: " + e.getMessage());
        } catch (Exception e) {
            System.out.println("Error adding store from JSON: " + e.getMessage());
            e.printStackTrace();
        }
    }

/*
    private static void updateStore(Scanner scanner) {
        try {
            // Prompt user for store name to update
            System.out.println("Enter the name of the store to update: ");
            String storeName = scanner.nextLine().trim();

            // Step 1: Get current store data
            boolean storeRetrieved = false;
            Map<String, Object> storeData = null;
            int retries = 0;
            final int MAX_RETRIES = 10;

            // Retry loop for getting store data
            while (!storeRetrieved && retries < MAX_RETRIES) {
                retries++;
                try {
                    System.out.println("Connecting to master server to retrieve store data (attempt " + retries + ")...");
                    Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
                    socket.setSoTimeout(5000);  // 5 second timeout

                    // Create streams
                    ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                    ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

                    // Send query request
                    protocol.Request request = new protocol.Request("QUERY_OPERATION", "GET_STORE_" + storeName);
                    out.writeObject(request);
                    out.flush();

                    // Get response
                    protocol.Response response = (protocol.Response) in.readObject();

                    // Check response
                    if (response == null) {
                        System.out.println("Received null response from server");
                    } else if (!"OK".equals(response.getStatus())) {
                        System.out.println("Store not found: " + storeName);
                        socket.close();
                        return;
                    } else {
                        storeData = (Map<String, Object>) response.getData();
                        storeRetrieved = true;
                    }

                    // Clean up
                    socket.close();

                } catch (Exception e) {
                    System.out.println("Error retrieving store data: " + e.getMessage());
                    System.out.println("Waiting before retry...");
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ie) {
                        // Ignore
                    }
                }
            }

            // Check if we got the store data
            if (!storeRetrieved || storeData == null) {
                System.out.println("Failed to retrieve store data after " + MAX_RETRIES + " attempts");
                return;
            }

            // Step 2: Update the store
            // Now prompt for updated values
            System.out.println("\nUpdating store: " + storeName);
            System.out.println("(Press Enter to keep current value)");

            System.out.println("Current latitude: " + storeData.get("latitude"));
            System.out.print("New latitude: ");
            String latitudeInput = scanner.nextLine().trim();
            double latitude = latitudeInput.isEmpty() ? 
                             (Double) storeData.get("latitude") : 
                             Double.parseDouble(latitudeInput);

            System.out.println("Current longitude: " + storeData.get("longitude"));
            System.out.print("New longitude: ");
            String longitudeInput = scanner.nextLine().trim();
            double longitude = longitudeInput.isEmpty() ? 
                              (Double) storeData.get("longitude") : 
                              Double.parseDouble(longitudeInput);

            System.out.println("Current food category: " + storeData.get("foodCategory"));
            System.out.print("New food category: ");
            String foodCategoryInput = scanner.nextLine().trim();
            String foodCategory = foodCategoryInput.isEmpty() ? 
                                 (String) storeData.get("foodCategory") : 
                                 foodCategoryInput;

            System.out.println("Current store logo: " + storeData.get("storeLogo"));
            System.out.print("New store logo: ");
            String storeLogoInput = scanner.nextLine().trim();
            String storeLogo = storeLogoInput.isEmpty() ? 
                              (String) storeData.get("storeLogo") : 
                              storeLogoInput;

            // Create updated store object
            models.Store updatedStore = new models.Store(
                storeName, 
                latitude, 
                longitude, 
                foodCategory, 
                ((Number) storeData.get("stars")).intValue(), 
                ((Number) storeData.get("noOfVotes")).intValue(), 
                storeLogo,
                new ArrayList<>(),  // Products will be maintained by the server
                ((Number) storeData.get("totalRevenue")).doubleValue()  // Preserve existing revenue
            );

            // Wait before connecting again
            System.out.println("\nPreparing to send update...");
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ie) {
                // Ignore
            }

            // Step 3: Send the update
            retries = 0;
            boolean updateSent = false;

            while (!updateSent && retries < MAX_RETRIES) {
                retries++;
                try {
                    System.out.println("Connecting to master server to send update (attempt " + retries + ")...");
                    Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
                    socket.setSoTimeout(10000);  // 10 second timeout

                    // Create streams
                    ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                    ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

                    // Create request
                    Map<String, Object> updateData = new HashMap<>();
                    updateData.put("operation", "UPDATE");
                    updateData.put("storeName", storeName);
                    updateData.put("store", updatedStore);
                    protocol.Request request = new protocol.Request("STORE_OPERATION", updateData);

                    // Send request
                    out.writeObject(request);
                    out.flush();

                    // Get response
                    protocol.Response response = (protocol.Response) in.readObject();
                    System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
                    updateSent = true;

                    // Clean up
                    socket.close();

                } catch (Exception e) {
                    System.out.println("Error sending update: " + e.getMessage());
                    if (retries < MAX_RETRIES) {
                        System.out.println("Waiting before retry...");
                        try {
                            Thread.sleep(2000);
                        } catch (InterruptedException ie) {
                            // Ignore
                        }
                    }
                }
            }

            if (!updateSent) {
                System.out.println("Failed to send update after " + MAX_RETRIES + " attempts");
            }

        } catch (Exception e) {
            System.out.println("Error updating store: " + e.getMessage());
            e.printStackTrace();
        }
    }
*/

    /*
     * Updates an existing store in the system.
     * Prompts the user for new store details and sends them to the master server.
     */
    private static void updateStore(Scanner scanner) {
        try {
            int retries = 0;
            final int MAX_RETRIES = 10;

            // Prompt user for store name to update
            System.out.println("Enter the name of the store to update: ");
            String storeName = scanner.nextLine().trim();

            // First, create a connection to fetch current store data
            Socket getSocket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream getOut = new ObjectOutputStream(getSocket.getOutputStream());
            ObjectInputStream getIn = new ObjectInputStream(getSocket.getInputStream());

            // Create request to get store
            protocol.Request getRequest = new protocol.Request("QUERY_OPERATION", "GET_STORE_" + storeName);

            // Send request to master server
            getOut.writeObject(getRequest);
            getOut.flush();

            // Receive response from master server with timeout
            protocol.Response getResponse = null;
            try {
                getSocket.setSoTimeout(5000);  // 5 second timeout
                getResponse = (protocol.Response) getIn.readObject();
                retries++;
            } catch (java.net.SocketTimeoutException e) {
                System.out.println("Retrying to get store data (attempt " + retries + ")...");

                // Retry logic
                while (retries < MAX_RETRIES) {
                    getSocket.close();
                    getSocket = new Socket(MASTER_ADDRESS, MASTER_PORT);
                    getOut = new ObjectOutputStream(getSocket.getOutputStream());
                    getIn = new ObjectInputStream(getSocket.getInputStream());
                    getOut.writeObject(getRequest);
                    getOut.flush();
                    getResponse = (protocol.Response) getIn.readObject();

                    if (getResponse == null || !"OK".equals(getResponse.getStatus())) {
                        System.out.println("Failed to get a valid response from server");
                        getSocket.close();
                        retries++;
                        Thread.sleep(2000);  // Wait before retrying
                    }
                }
            }

            // Check if we got a valid response
            if (getResponse == null) {
                System.out.println("Failed to get response from server");
                getSocket.close();
                return;
            }

            // Check if store exists
            if (!"OK".equals(getResponse.getStatus())) {
                System.out.println("Store not found: " + storeName);
                getSocket.close();
                return;
            }

            // Extract store data from response
            Map<String, Object> storeData = (Map<String, Object>) getResponse.getData();
            getSocket.close();

            // Now prompt for updated values
            System.out.println("Updating store: " + storeName);
            System.out.println("(Press Enter to keep current value)");

            System.out.println("Current latitude: " + storeData.get("latitude"));
            System.out.print("New latitude: ");
            String latitudeInput = scanner.nextLine().trim();
            double latitude = latitudeInput.isEmpty() ? 
                             (Double) storeData.get("latitude") : 
                             Double.parseDouble(latitudeInput);

            System.out.println("Current longitude: " + storeData.get("longitude"));
            System.out.print("New longitude: ");
            String longitudeInput = scanner.nextLine().trim();
            double longitude = longitudeInput.isEmpty() ? 
                              (Double) storeData.get("longitude") : 
                              Double.parseDouble(longitudeInput);

            System.out.println("Current food category: " + storeData.get("foodCategory"));
            System.out.print("New food category: ");
            String foodCategoryInput = scanner.nextLine().trim();
            String foodCategory = foodCategoryInput.isEmpty() ? 
                                 (String) storeData.get("foodCategory") : 
                                 foodCategoryInput;

            System.out.println("Current store logo: " + storeData.get("storeLogo"));
            System.out.print("New store logo: ");
            String storeLogoInput = scanner.nextLine().trim();
            String storeLogo = storeLogoInput.isEmpty() ? 
                              (String) storeData.get("storeLogo") : 
                              storeLogoInput;

            // Create updated store object with existing ratings and products
            models.Store updatedStore = new models.Store(
                storeName, 
                latitude, 
                longitude, 
                foodCategory, 
                ((Number) storeData.get("stars")).doubleValue(), 
                ((Number) storeData.get("noOfVotes")).intValue(), 
                storeLogo,
                new ArrayList<>(),  // Products will be maintained by the server
                0.0  // Revenue will be maintained by the server
            );

            // Create a new connection for the update operation
            Socket updateSocket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream updateOut = new ObjectOutputStream(updateSocket.getOutputStream());
            ObjectInputStream updateIn = new ObjectInputStream(updateSocket.getInputStream());

            // Create request to update store
            Map<String, Object> updateData = new HashMap<>();
            updateData.put("operation", "UPDATE");
            updateData.put("storeName", storeName);
            updateData.put("store", updatedStore);

            protocol.Request updateRequest = new protocol.Request("STORE_OPERATION", updateData);

            // Send request to master server
            updateOut.writeObject(updateRequest);

            // Receive response from master server
            protocol.Response updateResponse = (protocol.Response) updateIn.readObject();
            System.out.println("Response: " + updateResponse.getStatus() + " - " + updateResponse.getMessage());

            updateSocket.close();
        } catch (Exception e) {
            System.out.println("Error updating store: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /*
     * Removes a store from the system.
     * Prompts the user for the store name and sends a delete request to the master server.
     */
    private static void removeStore(Scanner scanner) {
        try {
            // Create socket connection to the master server
            Socket socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream());

            // Prompt user for store name to remove
            System.out.println("Enter the name of the store to remove: ");
            String storeName = scanner.nextLine().trim();

            // Create request to remove store
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "DELETE");
            operationData.put("storeName", storeName);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);

            // Send request to master server
            out.writeObject(request);

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());

            socket.close();
        } catch (Exception e) {
            System.out.println("Error removing store: " + e.getMessage());
        }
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

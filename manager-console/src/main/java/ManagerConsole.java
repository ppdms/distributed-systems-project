import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

import enums.PriceCategory;


/*
Manager should be able to:
Add stores
Add/remove available products
Add new products or remove old ones
Display total sales by product
Management can be done via console application

Initially, when a manager wants to add a store to the platform, they must provide
the store description in JSON file format, as attached, as well as a logo. You can have
a folder containing the JSON and the logo. The path of the logo will be contained
inside the JSON. The JSON will also contain a number of reviews and the store's rating
(1-5). Finally, it will contain an array of the products it provides and their prices.

The manager will be able to add or remove products from existing stores.
In case of product removal, the product will simply not be displayed to the customer,
but the products will still be displayed normally in the manager queries.

Additionally, they will be able to increase or decrease the stock of existing products.
Finally, in the manager function, total sales by store type and total sales by product
category should be displayed.
*/

/*
 * ManagerConsole is a command-line interface for managing food delivery stores.
 * It allows the user(manager) to add/remove stores and products, and view sales.
 */
public class ManagerConsole {
    private static final String MASTER_ADDRESS = "localhost";  // Master server address
    private static final int MASTER_PORT = 8080;  // Master server port

    private static Socket socket;
    private static ObjectOutputStream out;
    private static ObjectInputStream in;

    public static void main(String[] args) {
        int retries = 0;
        while (true) {
            try {
                socket = new Socket(MASTER_ADDRESS, MASTER_PORT);
                // Turn on TCP keep‐alive and disable Nagle so small writes don't stall
                socket.setKeepAlive(true);
                socket.setTcpNoDelay(true);

                out = new ObjectOutputStream(socket.getOutputStream());
                in = new ObjectInputStream(socket.getInputStream());
                break;
            } catch (IOException e) {
                retries++;
                System.err.println("Cannot connect to Master: " + e.getMessage() +
                                   " (attempt " + retries + "), retrying in 1s...");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.println("\nPlease select an option:");
            System.out.println(" 1. Add Store");
            System.out.println(" 2. Update Store");
            System.out.println(" 3. Remove Store");
            System.out.println(" 4. Add Product");
            System.out.println(" 5. Remove Product");
            System.out.println(" 6. Update Product Stock");
            System.out.println(" 7. View Sales");
            System.out.println(" 8. List All Stores");
            System.out.println(" 9. Exit");
            System.out.print("> ");

            String choice = scanner.nextLine().trim();
            switch (choice) {
                case "1": 
                    addStoreMenu(scanner); 
                    break;
                case "2": 
                    updateStore(scanner); 
                    break;
                case "3": 
                    removeStore(scanner); 
                    break;
                case "4": 
                    addProduct(scanner); 
                    break;
                case "5": 
                    removeProduct(scanner); 
                    break;
                case "6": 
                    updateProductStock(scanner); 
                    break;
                case "7": 
                    viewSales(scanner); 
                    break;
                case "8":
                    listAllStores(scanner);
                    break;
                case "9":
                    try { 
                        in.close(); 
                        out.close(); 
                        socket.close(); 
                    } catch(IOException ignore){}
                    System.out.println("Exiting the Manager Console.");
                    scanner.close();
                    return;
                default:
                    System.out.println("Invalid selection.");
            }
        }
    }

    /*
     * Adds a new store to the system.
     * Prompts the user for store details and sends them to the master server.
     */
    private static void addStore(Scanner scanner) {
        try {
            // Prompt user for store details
            System.out.print("Choose a store name: ");
            String storeName = scanner.nextLine().trim();
            if (storeName.isEmpty()) {
                System.out.println("Store name cannot be empty.");
                return;
            }

            System.out.print("Choose a latitude: ");
            String latitudeStr = scanner.nextLine().trim();
            if (latitudeStr.isEmpty()) {
                System.out.println("Latitude cannot be empty.");
                return;
            }
            double latitude;
            try {
                latitude = Double.parseDouble(latitudeStr);
                if (latitude < -90 || latitude > 90) {
                    System.out.println("Latitude must be between -90 and 90 degrees.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid latitude. Please enter a valid number.");
                return;
            }

            System.out.print("Choose a longitude: ");
            String longitudeStr = scanner.nextLine().trim();
            if (longitudeStr.isEmpty()) {
                System.out.println("Longitude cannot be empty.");
                return;
            }
            double longitude;
            try {
                longitude = Double.parseDouble(longitudeStr);
                if (longitude < -180 || longitude > 180) {
                    System.out.println("Longitude must be between -180 and 180 degrees.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid longitude. Please enter a valid number.");
                return;
            }

            System.out.print("Choose a food category: ");
            String foodCategory = scanner.nextLine().trim();
            if (foodCategory.isEmpty()) {
                System.out.println("Food category cannot be empty.");
                return;
            }

            System.out.print("Choose a store logo: ");
            String storeLogo = scanner.nextLine().trim();
            System.out.println("");

            // Create store object
            models.Store store = new models.Store(storeName, latitude, longitude, foodCategory, 0.0, 0, storeLogo, new ArrayList<models.Product>(), 0.0, null);

            // Create request to add store
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "ADD");
            operationData.put("storeName", storeName);
            operationData.put("store", store);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);

            // clear any cache and send
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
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
            // list JSON files in sample-data/stores
            String dirPath = System.getProperty("user.dir") + 
                                File.separator + "sample-data" + 
                                File.separator + "stores";

            File dir = new File(dirPath);
            String[] jsons = dir.list((d, n) -> n.toLowerCase().endsWith(".json"));
            if (jsons == null || jsons.length == 0) {
                System.out.println("No JSON files found in " + dirPath);
                return;
            }
            System.out.println("Available store JSON files:");
            for (int i = 0; i < jsons.length; i++) {
                System.out.printf("  %d. %s%n", i+1, jsons[i]);
            }
            System.out.print("Select a file by number: ");
            int idx = Integer.parseInt(scanner.nextLine().trim()) - 1;
            if (idx < 0 || idx >= jsons.length) {
                System.out.println("Invalid file selection.");
                return;
            }
            String filename = jsons[idx];
            // File filePath = new File(dirPath, filename);
            File jsonFile = new File(dir, filename);
            String filePath = jsonFile.getAbsolutePath();
            System.out.println("Loading store from: " + filePath);

            models.Store store = utils.DataLoader.loadStoreFromFile(filePath);
            if (store == null) {
                System.out.println("Failed to load store from file.");
                return;
            }

            // Calculate average product price
            double totalProductPrice = 0;
            int productCount = 0;
            if (store.getProducts() != null && !store.getProducts().isEmpty()) {
                for (models.Product p : store.getProducts()) {
                    totalProductPrice += p.getPrice();
                }
                productCount = store.getProducts().size();
            }
            double averagePrice = (productCount > 0) ? totalProductPrice / productCount : 0;

            // Determine price category
            PriceCategory priceCategory;
            if (averagePrice <= 5) {
                priceCategory = PriceCategory.$;
            } else if (averagePrice <= 15) {
                priceCategory = PriceCategory.$$;
            } else {
                priceCategory = PriceCategory.$$$;
            }

            System.out.println("Store loaded: " + store.getStoreName()
                               + " (" + store.getProducts().size() + " products)"
                               + " - Price Category: " + (priceCategory != null ? priceCategory.getCategory() : "Unknown"));

            // Set the calculated price category on the store object
            store.setPriceCategory(priceCategory);

            // send to master
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "ADD");
            operationData.put("storeName", store.getStoreName());
            operationData.put("store", store);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);
            out.reset();
            out.writeObject(request);
            out.flush();

            Object raw = in.readObject();
            if (!(raw instanceof protocol.Response)) {
                System.out.println("Invalid response.");
                return;
            }
            protocol.Response resp = (protocol.Response) raw;
            System.out.println("Response: " + resp.getStatus() + " - " + resp.getMessage());

        } catch (Exception e) {
            System.out.println("Error adding store from JSON: " + e.getMessage());
        }
    }

    /*
     * Updates an existing store in the system.
     * Prompts the user for new store details and sends them to the master server.
     */
    private static void updateStore(Scanner scanner) {
        try {
            int retries = 0;
            final int MAX_RETRIES = 10;

            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();
            
            String storeName;
            if ("1".equals(storeChoice)) {
                storeName = selectStore(scanner, "update");
                if (storeName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Enter the name of the store to update: ");
                storeName = scanner.nextLine().trim();
                if (storeName.isEmpty()) {
                    System.out.println("Store name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Create request to get store
            protocol.Request getRequest = new protocol.Request("QUERY_OPERATION", "GET_STORE_" + storeName);

            // Send request to master server
            out.reset();
            out.writeObject(getRequest);
            out.flush();

            // Receive response from master server with timeout
            protocol.Response getResponse = null;
            try {
                getResponse = (protocol.Response) in.readObject();
                retries++;
            } catch (java.net.SocketTimeoutException e) {
                System.out.println("Retrying to get store data (attempt " + retries + ")...");

                // Retry logic
                while (retries < MAX_RETRIES) {
                    out.reset();
                    out.writeObject(getRequest);
                    out.flush();
                    getResponse = (protocol.Response) in.readObject();

                    if (getResponse == null || !"OK".equals(getResponse.getStatus())) {
                        System.out.println("Failed to get a valid response from server");
                        retries++;
                        Thread.sleep(2000);  // Wait before retrying
                    }
                }
            }

            // Check if we got a valid response
            if (getResponse == null) {
                System.out.println("Failed to get response from server");
                return;
            }

            // Check if store exists
            if (!"OK".equals(getResponse.getStatus())) {
                System.out.println("Store not found: " + storeName);
                return;
            }

            // Extract store data from response
            Map<String, Object> storeData = (Map<String, Object>) getResponse.getData();

            // Now prompt for updated values
            System.out.println("Updating store: " + storeName);
            System.out.println("(Press Enter to keep current value)");

            System.out.println("Current latitude: " + storeData.get("latitude"));
            System.out.print("New latitude: ");
            String latitudeInput = scanner.nextLine().trim();
            double latitude;
            if (latitudeInput.isEmpty()) {
                latitude = (Double) storeData.get("latitude");
            } else {
                try {
                    latitude = Double.parseDouble(latitudeInput);
                    if (latitude < -90 || latitude > 90) {
                        System.out.println("Latitude must be between -90 and 90 degrees.");
                        return;
                    }
                } catch (NumberFormatException e) {
                    System.out.println("Invalid latitude. Please enter a valid number.");
                    return;
                }
            }

            System.out.println("Current longitude: " + storeData.get("longitude"));
            System.out.print("New longitude: ");
            String longitudeInput = scanner.nextLine().trim();
            double longitude;
            if (longitudeInput.isEmpty()) {
                longitude = (Double) storeData.get("longitude");
            } else {
                try {
                    longitude = Double.parseDouble(longitudeInput);
                    if (longitude < -180 || longitude > 180) {
                        System.out.println("Longitude must be between -180 and 180 degrees.");
                        return;
                    }
                } catch (NumberFormatException e) {
                    System.out.println("Invalid longitude. Please enter a valid number.");
                    return;
                }
            }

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

            // Fetch priceCategory from existing data, default to null if not found
            PriceCategory priceCategory = null;
            Object priceCategoryObj = storeData.get("priceCategory");
            if (priceCategoryObj != null) {
                if (priceCategoryObj instanceof PriceCategory) {
                    priceCategory = (PriceCategory) priceCategoryObj;
                } else if (priceCategoryObj instanceof String) {
                    try {
                        priceCategory = PriceCategory.valueOf((String) priceCategoryObj);
                    } catch (IllegalArgumentException e) {
                        System.out.println("Warning: Invalid price category: " + priceCategoryObj);
                    }
                }
            }

            // Create updated store object with existing ratings and products
            models.Store updatedStore = new models.Store(
                storeName, 
                latitude, 
                longitude, 
                foodCategory, 
                ((Number) storeData.get("stars")).doubleValue(), 
                ((Number) storeData.get("noOfVotes")).intValue(), 
                storeLogo,
                new ArrayList<models.Product>(),  // Products will be maintained by the server, ensure type
                0.0,  // Revenue will be maintained by the server
                priceCategory  // Pass fetched or default priceCategory
            );

            // Create request to update store
            Map<String, Object> updateData = new HashMap<>();
            updateData.put("operation", "UPDATE");
            updateData.put("storeName", storeName);
            updateData.put("store", updatedStore);

            protocol.Request updateRequest = new protocol.Request("STORE_OPERATION", updateData);

            // Send request to master server
            out.reset();
            out.writeObject(updateRequest);

            // Receive response from master server
            protocol.Response updateResponse = (protocol.Response) in.readObject();
            System.out.println("Response: " + updateResponse.getStatus() + " - " + updateResponse.getMessage());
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
            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();
            
            String storeName;
            if ("1".equals(storeChoice)) {
                storeName = selectStore(scanner, "removal");
                if (storeName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Enter the name of the store to remove: ");
                storeName = scanner.nextLine().trim();
                if (storeName.isEmpty()) {
                    System.out.println("Store name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Create request to remove store
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "DELETE");
            operationData.put("storeName", storeName);

            protocol.Request request = new protocol.Request("STORE_OPERATION", operationData);

            // Send request to master server
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            Object raw = in.readObject();
            if (!(raw instanceof protocol.Response)) {
                System.out.println("No valid response from server.");
            } else {
                protocol.Response response = (protocol.Response) raw;
                System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
            }
        } catch (Exception e) {
            System.out.println("Error removing store: " + e.getMessage());
        }
    }

    /*
     * Adds a new product to a store.
     * Prompts the user for store name and product details to add.
     */
    private static void addProduct(Scanner scanner) {
        try {
            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();
            
            String storeName;
            if ("1".equals(storeChoice)) {
                storeName = selectStore(scanner, "product addition");
                if (storeName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Enter store name for product addition: ");
                storeName = scanner.nextLine().trim();
                if (storeName.isEmpty()) {
                    System.out.println("Store name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            System.out.print("Enter product name: ");
            String productName = scanner.nextLine().trim();
            if (productName.isEmpty()) {
                System.out.println("Product name cannot be empty.");
                return;
            }

            System.out.print("Enter product type: ");
            String productType = scanner.nextLine().trim();
            if (productType.isEmpty()) {
                System.out.println("Product type cannot be empty.");
                return;
            }

            System.out.print("Enter initial stock quantity: ");
            String quantityStr = scanner.nextLine().trim();
            if (quantityStr.isEmpty()) {
                System.out.println("Stock quantity cannot be empty.");
                return;
            }
            int quantity;
            try {
                quantity = Integer.parseInt(quantityStr);
                if (quantity < 0) {
                    System.out.println("Stock quantity must be non-negative.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid stock quantity. Please enter a valid number.");
                return;
            }

            System.out.print("Enter product price: ");
            String priceStr = scanner.nextLine().trim();
            if (priceStr.isEmpty()) {
                System.out.println("Product price cannot be empty.");
                return;
            }
            double price;
            try {
                price = Double.parseDouble(priceStr);
                if (price < 0) {
                    System.out.println("Product price must be non-negative.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid price. Please enter a valid number.");
                return;
            }

            // Create a complete Product object
            models.Product product = new models.Product(productName, productType, quantity, price);

            // Create request to add product
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation",   "ADD");
            operationData.put("storeName",   storeName);
            operationData.put("productName", productName);
            operationData.put("productType", productType);
            operationData.put("availableAmount", quantity);
            operationData.put("price", price);

            protocol.Request request = new protocol.Request("PRODUCT_OPERATION", operationData);
            
            // Send request to master server
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
        } catch (Exception e) {
            System.out.println("Error adding product: " + e.getMessage());
        }
    }

    /*
     * Removes a product from a store.
     * Prompts the user for store name and product name to remove.
     */
    private static void removeProduct(Scanner scanner) {
        try {
            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();
            
            String storeName;
            if ("1".equals(storeChoice)) {
                storeName = selectStore(scanner, "product removal");
                if (storeName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Enter store name for product removal: ");
                storeName = scanner.nextLine().trim();
                if (storeName.isEmpty()) {
                    System.out.println("Store name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Interactive product selection
            System.out.println("Select input method for product:");
            System.out.println(" 1. Choose from available products");
            System.out.println(" 2. Enter product name manually");
            System.out.print("> ");
            String productChoice = scanner.nextLine().trim();
            
            String productName;
            if ("1".equals(productChoice)) {
                productName = selectProduct(scanner, storeName, "removal");
                if (productName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(productChoice)) {
                System.out.print("Enter product name to remove: ");
                productName = scanner.nextLine().trim();
                if (productName.isEmpty()) {
                    System.out.println("Product name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Create request to remove product
            Map<String, Object> operationData = new HashMap<>();
            operationData.put("operation", "REMOVE");
            operationData.put("storeName",   storeName);
            operationData.put("productName", productName);

            protocol.Request request = new protocol.Request("PRODUCT_OPERATION", operationData);

            // Send request to master server
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
        } catch (Exception e) {
            System.out.println("Error removing product: " + e.getMessage());
        }
    }

    /*
     * Updates the stock of an existing product.
     * Prompts the user for store name, product name, and new stock quantity.
     */
    private static void updateProductStock(Scanner scanner) {
        try {
            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();
            
            String storeName;
            if ("1".equals(storeChoice)) {
                storeName = selectStore(scanner, "stock update");
                if (storeName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Enter store name: ");
                storeName = scanner.nextLine().trim();
                if (storeName.isEmpty()) {
                    System.out.println("Store name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Interactive product selection
            System.out.println("Select input method for product:");
            System.out.println(" 1. Choose from available products");
            System.out.println(" 2. Enter product name manually");
            System.out.print("> ");
            String productChoice = scanner.nextLine().trim();
            
            String productName;
            if ("1".equals(productChoice)) {
                productName = selectProduct(scanner, storeName, "stock update");
                if (productName == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(productChoice)) {
                System.out.print("Enter product name: ");
                productName = scanner.nextLine().trim();
                if (productName.isEmpty()) {
                    System.out.println("Product name cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            System.out.print("Enter new stock quantity: ");
            String quantityStr = scanner.nextLine().trim();
            if (quantityStr.isEmpty()) {
                System.out.println("Stock quantity cannot be empty.");
                return;
            }
            int quantity;
            try {
                quantity = Integer.parseInt(quantityStr);
                if (quantity < 0) {
                    System.out.println("Stock quantity must be non-negative.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid stock quantity. Please enter a valid number.");
                return;
            }

            // Create request to update product stock
            Map<String,Object> operationData = new HashMap<>();
            operationData.put("operation",   "UPDATE");
            operationData.put("storeName",   storeName);
            operationData.put("productName", productName);
            operationData.put("availableAmount", quantity);

            protocol.Request request = new protocol.Request("PRODUCT_OPERATION", operationData);

            // Send request to master server
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            System.out.println("Response: " + response.getStatus() + " - " + response.getMessage());
        } catch (Exception e) {
            System.out.println("Error updating product stock: " + e.getMessage());
        }
    }

    /*
     * Views sales analysis for products.
     * Directly invokes the PRODUCT_SALES_ANALYSIS endpoint on the master server.
     */
    private static void viewSales(Scanner scanner) {
        try {
            // Create request to get sales analysis
            protocol.Request request = new protocol.Request("PRODUCT_SALES_ANALYSIS", null);
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve sales: " + response.getMessage());
                return;
            }

            // Extract sales analysis data
            @SuppressWarnings("unchecked")
            Map<String, Object> analysis = (Map<String, Object>) response.getData();
            @SuppressWarnings("unchecked")
            // Expect "salesByCategory" list (NEW)
            List<Map<String, Object>> details = (List<Map<String, Object>>) analysis.get("salesByCategory");

            if (details == null || details.isEmpty()) {
                System.out.println("\nNo sales data found by category.");
                return;
            }

            System.out.println("\nSales by Product Category:");  // Updated title
            for (Map<String, Object> m : details) {
                // Use keys defined in server's response
                System.out.printf("  Category: %s – Total Sales: %.2f, Quantity Sold: %d%n",
                                  m.get("productCategory"),
                                  m.get("totalSales"),
                                  m.get("quantitySold"));
            }

            // Optionally display overall totals if needed (already in analysis map)
            System.out.printf("\nOverall Total Sales: %.2f%n", (Double)analysis.get("totalSales"));
            System.out.printf("Overall Items Sold: %d%n", (Integer)analysis.get("totalItemsSold"));

        } catch (Exception e) {
            System.out.println("Error viewing sales: " + e.getMessage());
        }
    }

    /*
     * Displays a menu for adding a store, allowing the user to choose between JSON file or manual entry.
     */
    private static void addStoreMenu(Scanner scanner) {
        System.out.println("Select input method:");
        System.out.println(" 1. JSON file");
        System.out.println(" 2. Manual entry");
        System.out.print("> ");
        String sel = scanner.nextLine().trim();
        if ("1".equals(sel)) {
            addStoreJson(scanner);
        } else if ("2".equals(sel)) {
            addStore(scanner);
        } else {
            System.out.println("Invalid selection.");
        }
    }

    /*
     * Helper method to interactively select a store from available stores.
     * Returns the selected store name, or null if cancelled/failed.
     */
    private static String selectStore(Scanner scanner, String operation) {
        try {
            // Get all stores
            protocol.Request request = new protocol.Request("QUERY_OPERATION", "GET_ALL_STORES");
            out.reset();
            out.writeObject(request);
            out.flush();

            protocol.Response response = (protocol.Response) in.readObject();
            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve stores: " + response.getMessage());
                return null;
            }

            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> stores = (java.util.List<java.util.Map<String, Object>>) response.getData();

            if (stores == null || stores.isEmpty()) {
                System.out.println("No stores found in the system.");
                return null;
            }

            System.out.println("\nAvailable stores for " + operation + ":");
            for (int i = 0; i < stores.size(); i++) {
                java.util.Map<String, Object> store = stores.get(i);
                System.out.printf("  %d. %s (%s)%n", i + 1, store.get("storeName"), store.get("foodCategory"));
            }
            System.out.println("  0. Cancel");
            System.out.print("Select a store by number: ");

            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                System.out.println("Operation cancelled.");
                return null;
            }

            int choice;
            try {
                choice = Integer.parseInt(input);
            } catch (NumberFormatException e) {
                System.out.println("Invalid selection. Operation cancelled.");
                return null;
            }

            if (choice == 0) {
                System.out.println("Operation cancelled.");
                return null;
            }

            if (choice < 1 || choice > stores.size()) {
                System.out.println("Invalid selection. Operation cancelled.");
                return null;
            }

            return (String) stores.get(choice - 1).get("storeName");

        } catch (Exception e) {
            System.out.println("Error retrieving stores: " + e.getMessage());
            return null;
        }
    }

    /*
     * Helper method to interactively select a product from a store's products.
     * Returns the selected product name, or null if cancelled/failed.
     */
    private static String selectProduct(Scanner scanner, String storeName, String operation) {
        try {
            // Get store details including products
            protocol.Request request = new protocol.Request("QUERY_OPERATION", "GET_STORE_" + storeName);
            out.reset();
            out.writeObject(request);
            out.flush();

            protocol.Response response = (protocol.Response) in.readObject();
            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve store products: " + response.getMessage());
                return null;
            }

            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> storeData = (java.util.Map<String, Object>) response.getData();
            
            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> products = (java.util.List<java.util.Map<String, Object>>) storeData.get("products");

            if (products == null || products.isEmpty()) {
                System.out.println("No products found in store: " + storeName);
                return null;
            }

            System.out.println("\nAvailable products in " + storeName + " for " + operation + ":");
            for (int i = 0; i < products.size(); i++) {
                java.util.Map<String, Object> product = products.get(i);
                System.out.printf("  %d. %s (%s) - Stock: %d, Price: $%.2f%n", 
                    i + 1, 
                    product.get("productName"), 
                    product.get("productType"),
                    product.get("availableAmount"),
                    product.get("price"));
            }
            System.out.println("  0. Cancel");
            System.out.print("Select a product by number: ");

            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                System.out.println("Operation cancelled.");
                return null;
            }

            int choice;
            try {
                choice = Integer.parseInt(input);
            } catch (NumberFormatException e) {
                System.out.println("Invalid selection. Operation cancelled.");
                return null;
            }

            if (choice == 0) {
                System.out.println("Operation cancelled.");
                return null;
            }

            if (choice < 1 || choice > products.size()) {
                System.out.println("Invalid selection. Operation cancelled.");
                return null;
            }

            return (String) products.get(choice - 1).get("productName");

        } catch (Exception e) {
            System.out.println("Error retrieving products: " + e.getMessage());
            return null;
        }
    }

    /*
     * Lists all available stores in the system.
     */
    private static void listAllStores(Scanner scanner) {
        try {
            // Create request to get all stores
            protocol.Request request = new protocol.Request("QUERY_OPERATION", "GET_ALL_STORES");
            
            // Send request to master server
            out.reset();
            out.writeObject(request);
            out.flush();

            // Receive response from master server
            protocol.Response response = (protocol.Response) in.readObject();
            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve stores: " + response.getMessage());
                return;
            }

            // Extract stores data
            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> stores = (java.util.List<java.util.Map<String, Object>>) response.getData();

            if (stores == null || stores.isEmpty()) {
                System.out.println("\nNo stores found in the system.");
                return;
            }

            System.out.println("\nAvailable Stores:");
            System.out.println("==================");
            for (java.util.Map<String, Object> store : stores) {
                System.out.printf("Store: %s%n", store.get("storeName"));
                System.out.printf("  Location: (%.6f, %.6f)%n", store.get("latitude"), store.get("longitude"));
                System.out.printf("  Category: %s%n", store.get("foodCategory"));
                System.out.printf("  Rating: %.1f stars (%d votes)%n", store.get("stars"), store.get("noOfVotes"));
                
                @SuppressWarnings("unchecked")
                java.util.List<java.util.Map<String, Object>> products = (java.util.List<java.util.Map<String, Object>>) store.get("products");
                if (products != null && !products.isEmpty()) {
                    System.out.printf("  Products: %d items%n", products.size());
                } else {
                    System.out.println("  Products: No products available");
                }
                System.out.println();
            }
            
            System.out.printf("Total stores: %d%n", stores.size());

        } catch (Exception e) {
            System.out.println("Error listing stores: " + e.getMessage());
        }
    }
}

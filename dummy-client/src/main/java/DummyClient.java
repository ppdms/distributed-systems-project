import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

import models.Order;
import models.Order.OrderItem;
import protocol.Request;
import protocol.Response;
import enums.PriceCategory;

public class DummyClient {

    private static final String SERVER_ADDRESS = "localhost";
    private static final int SERVER_PORT = 8080;

    private static ObjectOutputStream out;
    private static ObjectInputStream in;

    public static void main(String[] args) {
        // Keep trying to connect until successful
        Socket socket = null;
        while (socket == null) {
            try {
                socket = new Socket(SERVER_ADDRESS, SERVER_PORT);
            } catch (Exception e) {
                System.out.println("Failed to connect to server, retrying in 1 second...");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        try (Socket s = socket;
             ObjectOutputStream outStream = new ObjectOutputStream(s.getOutputStream());
             ObjectInputStream inStream = new ObjectInputStream(s.getInputStream());
             Scanner scanner = new Scanner(System.in)) {

            out = outStream;
            in = inStream;

            while (true) {
                System.out.println("\nChoose action:");
                System.out.println(" 1. Filter stores");
                System.out.println(" 2. Purchase");
                System.out.println(" 3. List all stores");
                System.out.println(" 4. Exit");
                System.out.print("> ");

                // Read user choice and handle accordingly
                String choice = scanner.nextLine().trim();
                if ("4".equals(choice)) break;

                switch (choice) {
                    case "1":
                        handleFilterStores(scanner);
                        break;
                    case "2":
                        handlePurchase(scanner);
                        break;
                    case "3":
                        handleListAllStores(scanner);
                        break;
                    default:
                        System.out.println("Invalid choice, try again.");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Helper method to interactively select a store from available stores.
     */
    private static String selectStore(Scanner scanner, String operation) {
        try {
            // Get all stores
            out.writeObject(new Request("QUERY_OPERATION", "GET_ALL_STORES"));
            Response response = (Response) in.readObject();

            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve stores: " + response.getMessage());
                return null;
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> stores = (List<Map<String, Object>>) response.getData();

            if (stores == null || stores.isEmpty()) {
                System.out.println("No stores found in the system.");
                return null;
            }

            System.out.println("\nAvailable stores for " + operation + ":");
            for (int i = 0; i < stores.size(); i++) {
                Map<String, Object> store = stores.get(i);
                System.out.printf("  %d. %s (%s) - Rating: %.1f stars%n", 
                    i + 1, 
                    store.get("storeName"), 
                    store.get("foodCategory"),
                    store.get("stars"));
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

    /**
     * Helper method to interactively select products from a store.
     */
    private static List<OrderItem> selectProducts(Scanner scanner, String storeName, List<Map<String, Object>> products) {
        List<OrderItem> items = new ArrayList<>();

        while (true) {
            System.out.println("\nSelect input method for product:");
            System.out.println(" 1. Choose from available products");
            System.out.println(" 2. Enter product name manually");
            System.out.println(" 3. Finish order");
            System.out.print("> ");

            String choice = scanner.nextLine().trim();

            if ("3".equals(choice)) {
                break;
            }

            String productName = null;
            Map<String, Object> selectedProduct = null;

            if ("1".equals(choice)) {
                // Interactive product selection
                System.out.println("\nAvailable products in " + storeName + ":");
                for (int i = 0; i < products.size(); i++) {
                    Map<String, Object> product = products.get(i);
                    System.out.printf("  %d. %s - Price: $%.2f, Available: %d%n", 
                        i + 1, 
                        product.get("productName"), 
                        product.get("price"),
                        product.get("availableAmount"));
                }
                System.out.println("  0. Cancel");
                System.out.print("Select a product by number: ");

                String input = scanner.nextLine().trim();
                if (input.isEmpty() || "0".equals(input)) {
                    continue;
                }

                try {
                    int productChoice = Integer.parseInt(input);
                    if (productChoice < 1 || productChoice > products.size()) {
                        System.out.println("Invalid selection.");
                        continue;
                    }
                    selectedProduct = products.get(productChoice - 1);
                    productName = (String) selectedProduct.get("productName");
                } catch (NumberFormatException e) {
                    System.out.println("Invalid selection.");
                    continue;
                }
            } else if ("2".equals(choice)) {
                // Manual product entry
                System.out.print("Enter product name: ");
                productName = scanner.nextLine().trim();
                if (productName.isEmpty()) {
                    continue;
                }

                final String finalProductName = productName;
                selectedProduct = products.stream()
                    .filter(m -> finalProductName.equals(m.get("productName")))
                    .findFirst().orElse(null);
                if (selectedProduct == null) {
                    System.out.println("Product not found: " + productName);
                    continue;
                }
            } else {
                System.out.println("Invalid selection.");
                continue;
            }

            // Get quantity
            int availableAmount = ((Number) selectedProduct.get("availableAmount")).intValue();
            double price = ((Number) selectedProduct.get("price")).doubleValue();

            System.out.printf("Selected: %s (Available: %d, Price: $%.2f)%n", 
                productName, availableAmount, price);
            System.out.print("Enter quantity: ");

            String qtyStr = scanner.nextLine().trim();
            if (qtyStr.isEmpty()) {
                continue;
            }

            int quantity;
            try {
                quantity = Integer.parseInt(qtyStr);
                if (quantity <= 0) {
                    System.out.println("Quantity must be positive.");
                    continue;
                }
                if (quantity > availableAmount) {
                    System.out.println("Requested quantity (" + quantity + ") exceeds available amount (" + availableAmount + ").");
                    continue;
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid quantity. Please enter a valid number.");
                continue;
            }

            items.add(new OrderItem(productName, quantity, price));
            System.out.printf("Added %d x %s to order (Subtotal: $%.2f)%n", 
                quantity, productName, quantity * price);
        }

        return items;
    }

    /**
     * Helper method to interactively build filter criteria.
     */
    private static Map<String, Object> buildFilterCriteria(Scanner scanner) {
        Map<String, Object> criteria = new HashMap<>();

        while (true) {
            System.out.println("\nSelect filter to add:");
            System.out.println(" 1. Food Category");
            System.out.println(" 2. Minimum Stars Rating");
            System.out.println(" 3. Maximum Stars Rating");
            System.out.println(" 4. Price Category");
            System.out.println(" 5. Minimum Number of Votes");
            System.out.println(" 6. Location (Latitude range)");
            System.out.println(" 7. Location (Longitude range)");
            System.out.println(" 8. Manual entry (key=value)");
            System.out.println(" 9. Show current filters");
            System.out.println(" 0. Finish and apply filters");
            System.out.print("> ");

            String choice = scanner.nextLine().trim();

            // Validate choice and call appropriate method
            if ("0".equals(choice)) {
                break;
            }

            switch (choice) {
                case "1":
                    addFoodCategoryFilter(scanner, criteria);
                    break;
                case "2":
                    addMinStarsFilter(scanner, criteria);
                    break;
                case "3":
                    addMaxStarsFilter(scanner, criteria);
                    break;
                case "4":
                    addPriceCategoryFilter(scanner, criteria);
                    break;
                case "5":
                    addMinVotesFilter(scanner, criteria);
                    break;
                case "6":
                    addLatitudeRangeFilter(scanner, criteria);
                    break;
                case "7":
                    addLongitudeRangeFilter(scanner, criteria);
                    break;
                case "8":
                    addManualFilter(scanner, criteria);
                    break;
                case "9":
                    showCurrentFilters(criteria);
                    break;
                default:
                    System.out.println("Invalid selection. Please try again.");
            }
        }

        return criteria;
    }

    /**
     * Add a food category filter based on user selection.
     */
    private static void addFoodCategoryFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.println("\nCommon food categories:");
        System.out.println(" 1. pizzeria");
        System.out.println(" 2. chinese");
        System.out.println(" 3. italian");
        System.out.println(" 4. mexican");
        System.out.println(" 5. indian");
        System.out.println(" 6. american");
        System.out.println(" 7. japanese");
        System.out.println(" 8. Custom category");
        System.out.print("Select category or enter custom: ");

        String choice = scanner.nextLine().trim();
        String category = null;

        // Map user input to food category
        switch (choice) {
            case "1": category = "pizzeria"; break;
            case "2": category = "chinese"; break;
            case "3": category = "italian"; break;
            case "4": category = "mexican"; break;
            case "5": category = "indian"; break;
            case "6": category = "american"; break;
            case "7": category = "japanese"; break;
            case "8":
                System.out.print("Enter custom food category: ");
                category = scanner.nextLine().trim();
                break;
            default:
                // Treat as custom input
                category = choice;
        }

        if (!category.isEmpty()) {
            criteria.put("foodCategory", category);
            System.out.println("Added filter: Food Category = " + category);
        }
    }

    /**
     * Add a minimum stars rating filter based on user input.
     */
    private static void addMinStarsFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter minimum stars rating (0.0 - 5.0): ");
        String input = scanner.nextLine().trim();
        if (!input.isEmpty()) {
            try {
                double minStars = Double.parseDouble(input);
                if (minStars >= 0.0 && minStars <= 5.0) {
                    criteria.put("minStars", minStars);
                    System.out.println("Added filter: Minimum Stars = " + minStars);
                } else {
                    System.out.println("Invalid rating. Must be between 0.0 and 5.0.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number format.");
            }
        }
    }

    /**
     * Add a maximum stars rating filter based on user input.
     */
    private static void addMaxStarsFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter maximum stars rating (0.0 - 5.0): ");
        String input = scanner.nextLine().trim();
        if (!input.isEmpty()) {
            try {
                double maxStars = Double.parseDouble(input);
                if (maxStars >= 0.0 && maxStars <= 5.0) {
                    criteria.put("maxStars", maxStars);
                    System.out.println("Added filter: Maximum Stars = " + maxStars);
                } else {
                    System.out.println("Invalid rating. Must be between 0.0 and 5.0.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number format.");
            }
        }
    }

    /**
     * Add a price category filter based on user selection.
     */
    private static void addPriceCategoryFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.println("\nPrice categories:");
        System.out.println(" 1. $ (Budget - up to $5 average)");
        System.out.println(" 2. $$ (Moderate - $5-15 average)");
        System.out.println(" 3. $$$ (Expensive - $15+ average)");
        System.out.print("Select price category: ");

        String choice = scanner.nextLine().trim();
        PriceCategory priceCategory;

        // Map user input to PriceCategory enum
        switch (choice) {
            case "1": priceCategory = PriceCategory.$; break;
            case "2": priceCategory = PriceCategory.$$; break;
            case "3": priceCategory = PriceCategory.$$$; break;
            default:
                System.out.println("Invalid selection.");
                return;
        }

        criteria.put("priceCategory", priceCategory.toString());
        System.out.println("Added filter: Price Category = " + priceCategory.toString());
    }

    /**
     * Add a minimum votes filter based on user input.
     */
    private static void addMinVotesFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter minimum number of votes: ");
        String input = scanner.nextLine().trim();
        if (!input.isEmpty()) {
            try {
                int minVotes = Integer.parseInt(input);
                if (minVotes >= 0) {
                    criteria.put("minVotes", minVotes);
                    System.out.println("Added filter: Minimum Votes = " + minVotes);
                } else {
                    System.out.println("Invalid number. Must be non-negative.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number format.");
            }
        }
    }

    /**
     * Add latitude and longitude range filters based on user input.
     */
    private static void addLatitudeRangeFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter minimum latitude: ");
        String minInput = scanner.nextLine().trim();
        System.out.print("Enter maximum latitude: ");
        String maxInput = scanner.nextLine().trim();

        if (!minInput.isEmpty() && !maxInput.isEmpty()) {
            try {
                double minLat = Double.parseDouble(minInput);
                double maxLat = Double.parseDouble(maxInput);
                if (minLat <= maxLat) {
                    criteria.put("minLatitude", minLat);
                    criteria.put("maxLatitude", maxLat);
                    System.out.println("Added filter: Latitude range = " + minLat + " to " + maxLat);
                } else {
                    System.out.println("Invalid range. Minimum must be less than or equal to maximum.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number format.");
            }
        }
    }

    /**
     * Add longitude range filters based on user input.
     */
    private static void addLongitudeRangeFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter minimum longitude: ");
        String minInput = scanner.nextLine().trim();
        System.out.print("Enter maximum longitude: ");
        String maxInput = scanner.nextLine().trim();

        if (!minInput.isEmpty() && !maxInput.isEmpty()) {
            try {
                double minLon = Double.parseDouble(minInput);
                double maxLon = Double.parseDouble(maxInput);
                if (minLon <= maxLon) {
                    criteria.put("minLongitude", minLon);
                    criteria.put("maxLongitude", maxLon);
                    System.out.println("Added filter: Longitude range = " + minLon + " to " + maxLon);
                } else {
                    System.out.println("Invalid range. Minimum must be less than or equal to maximum.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number format.");
            }
        }
    }

    /**
     * Add a manual filter based on user input in key=value format.
     */
    private static void addManualFilter(Scanner scanner, Map<String, Object> criteria) {
        System.out.print("Enter filter (key=value): ");
        String line = scanner.nextLine().trim();
        if (!line.isEmpty()) {
            String[] parts = line.split("=", 2);
            if (parts.length == 2) {
                String key = parts[0].trim();
                Object value = parseValue(parts[1].trim());
                criteria.put(key, value);
                System.out.println("Added filter: " + key + " = " + value);
            } else {
                System.out.println("Invalid format. Use key=value format.");
            }
        }
    }

    /**
     * Show currently set filters.
     */
    private static void showCurrentFilters(Map<String, Object> criteria) {
        if (criteria.isEmpty()) {
            System.out.println("\nNo filters currently set.");
        } else {
            System.out.println("\nCurrent filters:");
            criteria.forEach((key, value) -> 
                System.out.println("  " + key + " = " + value));
        }
    }

    /**
     * Handle filter stores functionality.
     */
    private static void handleFilterStores(Scanner scanner) {
        try {
            // Build filter criteria interactively
            Map<String, Object> criteria = buildFilterCriteria(scanner);

            if (criteria.isEmpty()) {
                System.out.println("No filters specified. Showing all stores.");
            } else {
                System.out.println("\nApplying filters...");
                showCurrentFilters(criteria);
            }

            // Send filter request
            out.writeObject(new Request("FILTER_STORES", criteria));
            Response filterResp = (Response) in.readObject();

            if ("OK".equals(filterResp.getStatus())) {
                @SuppressWarnings("unchecked")
                List<Map<String,Object>> stores = (List<Map<String,Object>>) filterResp.getData();

                if (stores.isEmpty()) {
                    System.out.println("\nNo stores match the specified criteria.");
                } else {
                    System.out.println("\nFiltered stores (" + stores.size() + " found):");
                    for (int i = 0; i < stores.size(); i++) {
                        Map<String, Object> store = stores.get(i);
                        System.out.printf("%d. %s (%s) - Rating: %.1f stars%n", 
                            i + 1,
                            store.get("storeName"), 
                            store.get("foodCategory"),
                            store.get("stars"));
                    }
                }

                // Prompt for details
                System.out.print("\nEnter store number or name to view details (or press Enter to skip): ");
                String storeChoice = scanner.nextLine().trim();
                if (!storeChoice.isBlank()) {
                    String storeName = null;

                    // Check if input is a number (store selection by index)
                    try {
                        int storeIndex = Integer.parseInt(storeChoice);
                        if (storeIndex >= 1 && storeIndex <= stores.size()) {
                            storeName = (String) stores.get(storeIndex - 1).get("storeName");
                        } else {
                            System.out.println("Invalid store number.");
                            return;
                        }
                    } catch (NumberFormatException e) {
                        // Treat as store name
                        storeName = storeChoice;
                    }

                    out.writeObject(new Request("QUERY_OPERATION", "GET_STORE_" + storeName));
                    Response detailResp = (Response) in.readObject();
                    if ("OK".equals(detailResp.getStatus())) {
                        @SuppressWarnings("unchecked")
                        Map<String,Object> storeMap = (Map<String,Object>) detailResp.getData();
                        System.out.println("\nStore Details for: " + storeName);
                        System.out.println("=".repeat(40));
                        storeMap.forEach((k,v) -> {
                            if ("products".equals(k) && v instanceof List) {
                                @SuppressWarnings("unchecked")
                                List<Map<String,Object>> prods = (List<Map<String,Object>>) v;
                                System.out.println("Products (" + prods.size() + " items):");
                                prods.forEach(p -> System.out.printf(
                                  "  • %s - $%.2f (Available: %d)%n",
                                  p.get("productName"),
                                  p.get("price"),
                                  p.get("availableAmount")));
                            } else {
                                System.out.println(k + ": " + v);
                            }
                        });
                    } else {
                        System.out.println("Error fetching details: "
                            + detailResp.getStatus()
                            + " – "
                            + detailResp.getMessage());
                    }
                }
            } else {
                System.out.println("Error: " 
                    + filterResp.getStatus() 
                    + " – " 
                    + filterResp.getMessage());
            }
        } catch (Exception e) {
            System.out.println("Error filtering stores: " + e.getMessage());
        }
    }

    /**
     * Handle purchase functionality with interactive selection.
     */
    private static void handlePurchase(Scanner scanner) {
        try {
            // Interactive store selection
            System.out.println("Select input method for store:");
            System.out.println(" 1. Choose from available stores");
            System.out.println(" 2. Enter store name manually");
            System.out.print("> ");
            String storeChoice = scanner.nextLine().trim();

            String storeId;
            if ("1".equals(storeChoice)) {
                storeId = selectStore(scanner, "purchase");
                if (storeId == null) {
                    return; // Operation cancelled
                }
            } else if ("2".equals(storeChoice)) {
                System.out.print("Store ID: ");
                storeId = scanner.nextLine().trim();
                if (storeId.isEmpty()) {
                    System.out.println("Store ID cannot be empty.");
                    return;
                }
            } else {
                System.out.println("Invalid selection.");
                return;
            }

            // Fetch store details
            out.writeObject(new Request("QUERY_OPERATION", "GET_STORE_" + storeId));
            Response detailResp = (Response) in.readObject();
            if (!"OK".equals(detailResp.getStatus())) {
                System.out.println("Error fetching store details: " + detailResp.getMessage());
                return;
            }

            @SuppressWarnings("unchecked")
            Map<String,Object> storeMap = (Map<String,Object>) detailResp.getData();
            @SuppressWarnings("unchecked")
            List<Map<String,Object>> products = (List<Map<String,Object>>) storeMap.get("products");

            if (products == null || products.isEmpty()) {
                System.out.println("No products found for store: " + storeId);
                return;
            }

            // Show products and get order items
            System.out.println("\nAvailable products:");
            products.forEach(p -> System.out.println(
              "  Name: " + p.get("productName") +
              ", Price: $" + p.get("price") +
              ", Available: " + p.get("availableAmount")
            ));

            List<OrderItem> items = selectProducts(scanner, storeId, products);

            if (items.isEmpty()) {
                System.out.println("No items added to order.");
                return;
            }

            // Show order summary
            System.out.println("\nOrder Summary:");
            double totalAmount = 0;
            for (OrderItem item : items) {
                double subtotal = item.getPrice() * item.getQuantity();
                totalAmount += subtotal;
                System.out.printf("  %d x %s @ $%.2f = $%.2f%n", 
                    item.getQuantity(), item.getProductName(), item.getPrice(), subtotal);
            }
            System.out.printf("Total: $%.2f%n", totalAmount);

            System.out.print("Confirm order? (y/N): ");
            String confirm = scanner.nextLine().trim().toLowerCase();
            if (!"y".equals(confirm) && !"yes".equals(confirm)) {
                System.out.println("Order cancelled.");
                return;
            }

            // Create and submit order
            String orderId = UUID.randomUUID().toString();
            String customerId = "dummyCustomer";
            Order order = new Order(orderId, customerId, storeId, items, totalAmount);

            out.writeObject(new Request("ORDER_PROCESSING", order));
            Response purchaseResp = (Response) in.readObject();

            System.out.println("Purchase status: " + purchaseResp.getStatus());
            System.out.println("Message: " + purchaseResp.getMessage());
            if ("OK".equals(purchaseResp.getStatus())) {
                System.out.println("Order ID: " + purchaseResp.getData());
            }

        } catch (Exception e) {
            System.out.println("Error processing purchase: " + e.getMessage());
        }
    }

    /**
     * Handle list all stores functionality.
     */
    private static void handleListAllStores(Scanner scanner) {
        try {
            out.writeObject(new Request("QUERY_OPERATION", "GET_ALL_STORES"));
            Response response = (Response) in.readObject();

            if (!"OK".equals(response.getStatus())) {
                System.out.println("Failed to retrieve stores: " + response.getMessage());
                return;
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> stores = (List<Map<String, Object>>) response.getData();

            if (stores == null || stores.isEmpty()) {
                System.out.println("\nNo stores found in the system.");
                return;
            }

            System.out.println("\nAvailable Stores:");
            System.out.println("==================");
            for (Map<String, Object> store : stores) {
                System.out.printf("Store: %s%n", store.get("storeName"));
                System.out.printf("  Location: (%.6f, %.6f)%n", store.get("latitude"), store.get("longitude"));
                System.out.printf("  Category: %s%n", store.get("foodCategory"));
                System.out.printf("  Rating: %.1f stars (%d votes)%n", store.get("stars"), store.get("noOfVotes"));

                @SuppressWarnings("unchecked")
                List<Map<String, Object>> products = (List<Map<String, Object>>) store.get("products");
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

    /**
     * Helper method to parse a value from string to appropriate type.
     * It tries to parse as Double first, then Long, and defaults to String.
     */
    private static Object parseValue(String val) {
        try {
            if (val.contains(".")) return Double.parseDouble(val);
            else                 return Long.parseLong(val);
        } catch (NumberFormatException e) {
            return val;
        }
    }
}

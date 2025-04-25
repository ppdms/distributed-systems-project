import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

import enums.OrderStatus;
import models.Order;
import models.Order.OrderItem;
import protocol.Request;
import protocol.Response;

public class DummyClient {

    private static final String SERVER_ADDRESS = "localhost";
    private static final int SERVER_PORT = 8080;

    public static void main(String[] args) {
        // keep trying to connect until successful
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
             ObjectOutputStream out = new ObjectOutputStream(s.getOutputStream());
             ObjectInputStream in = new ObjectInputStream(s.getInputStream());
             Scanner scanner = new Scanner(System.in)) {

            while (true) {
                System.out.println("\nChoose action: 1) Filter stores  2) Purchase  3) Exit");
                String choice = scanner.nextLine().trim();
                if ("3".equals(choice)) break;

                switch (choice) {
                    case "1":
                        // Build filter criteria
                        Map<String, Object> criteria = new HashMap<>();
                        System.out.println("Enter filter criteria (key=value), empty line to finish:");
                        while (true) {
                            String line = scanner.nextLine();
                            if (line.isBlank()) break;
                            String[] parts = line.split("=", 2);
                            if (parts.length == 2) {
                                criteria.put(parts[0].trim(), parseValue(parts[1].trim()));
                            }
                        }
                        // Send filter request
                        out.writeObject(new Request("FILTER_STORES", criteria));
                        Response filterResp = (Response) in.readObject();
                        if ("OK".equals(filterResp.getStatus())) {
                            System.out.println("Filtered stores:");
                            @SuppressWarnings("unchecked")
                            List<Map<String,Object>> stores = (List<Map<String,Object>>) filterResp.getData();
                            stores.forEach(store -> System.out.println(store));

                            // Prompt for details
                            System.out.print("Enter storeName to view details (or press Enter to skip): ");
                            String storeChoice = scanner.nextLine().trim();
                            if (!storeChoice.isBlank()) {
                                out.writeObject(new Request("QUERY_OPERATION", "GET_STORE_" + storeChoice));
                                Response detailResp = (Response) in.readObject();
                                if ("OK".equals(detailResp.getStatus())) {
                                    @SuppressWarnings("unchecked")
                                    Map<String,Object> storeMap = (Map<String,Object>) detailResp.getData();
                                    System.out.println("\nStore Details:");
                                    storeMap.forEach((k,v) -> {
                                        if ("products".equals(k) && v instanceof List) {
                                            System.out.println("Products:");
                                            @SuppressWarnings("unchecked")
                                            List<Map<String,Object>> prods = (List<Map<String,Object>>) v;
                                            prods.forEach(p -> System.out.println(
                                              ", Name: " + p.get("productName")
                                              + ", Price: " + p.get("price")
                                              + ", Available: " + p.get("availableAmount")));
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
                        break;

                    case "2":
                        // 1) Ask for storeId, fetch its details so we know prices/stock
                        System.out.print("Store ID: ");
                        String storeId = scanner.nextLine().trim();
                        out.writeObject(new Request("QUERY_OPERATION", "GET_STORE_" + storeId));
                        Response detailResp = (Response) in.readObject();
                        if (!"OK".equals(detailResp.getStatus())) {
                            System.out.println("Error fetching store details: " + detailResp.getMessage());
                            break;
                        }
                        @SuppressWarnings("unchecked")
                        Map<String,Object> storeMap = (Map<String,Object>) detailResp.getData();
                        @SuppressWarnings("unchecked")
                        List<Map<String,Object>> products = (List<Map<String,Object>>) storeMap.get("products");
                        if (products.isEmpty()) {
                            System.out.println("No products found for store: " + storeId);
                            break;
                        }

                        // 2) Show products and build a list of OrderItem
                        System.out.println("Available products:");
                        products.forEach(p -> System.out.println(
                          "  Name: " + p.get("productName") +
                          ", Price: " + p.get("price") +
                          ", Available: " + p.get("availableAmount")
                        ));

                        List<OrderItem> items = new ArrayList<>();
                        while (true) {
                            System.out.print("Enter product name to add (or empty to finish): ");
                            String prodName = scanner.nextLine().trim();
                            if (prodName.isEmpty()) break;

                            Map<String,Object> found = products.stream()
                                .filter(m -> prodName.equals(m.get("productName")))
                                .findFirst().orElse(null);
                            if (found == null) {
                                System.out.println("Product not found: " + prodName);
                                continue;
                            }
                            double price = ((Number)found.get("price")).doubleValue();
                            System.out.print("Quantity: ");
                            int qty = Integer.parseInt(scanner.nextLine().trim());
                            items.add(new OrderItem(prodName, qty, price));
                        }
                        if (items.isEmpty()) {
                            System.out.println("No items added to order.");
                            break;
                        }

                        // 3) Compute total amount and construct Order
                        double totalAmount = items.stream()
                            .mapToDouble(item -> item.getPrice() * item.getQuantity())
                            .sum();
                        String orderId = UUID.randomUUID().toString();
                        String customerId = "dummyCustomer"; // or prompt if you like
                        Order order = new Order(
                            orderId,
                            customerId,
                            storeId,
                            items,
                            totalAmount,
                            OrderStatus.PENDING
                        );
                        out.writeObject(new Request("ORDER_PROCESSING", order));

                        // 4) Read and display response
                        Response purchaseResp = (Response) in.readObject();
                        System.out.println("Purchase status: " + purchaseResp.getStatus());
                        System.out.println("Message: " + purchaseResp.getMessage());
                        break;

                    default:
                        System.out.println("Invalid choice, try again.");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static Object parseValue(String val) {
        try {
            if (val.contains(".")) return Double.parseDouble(val);
            else                 return Long.parseLong(val);
        } catch (NumberFormatException e) {
            return val;
        }
    }
}

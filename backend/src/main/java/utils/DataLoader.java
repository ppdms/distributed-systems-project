package utils;

import org.json.JSONArray;
import org.json.JSONObject;
import models.Product;
import models.Store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * DataLoader is a utility class for loading sample data from JSON files
 */
public class DataLoader {

    /**
     * Loads all store data from JSON files in the specified directory
     * 
     * @return a list of Store objects created from the JSON files
     */
    public static List<Store> loadStoresFromDirectory(String directoryPath) {
        List<Store> stores = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(Paths.get(directoryPath))) {
            // Get all JSON files in the directory
            List<Path> jsonFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".json"))
                    .collect(Collectors.toList());

            // Process each JSON file
            for (Path jsonFile : jsonFiles) {
                try {
                    Store store = loadStoreFromFile(jsonFile.toString());
                    if (store != null) {
                        stores.add(store);
                        System.out.println("Loaded store: " + store.getStoreName());
                    }
                } catch (Exception e) {
                    System.err.println("Error loading store from " + jsonFile + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Error accessing directory " + directoryPath + ": " + e.getMessage());
        }

        return stores;
    }

    /**
     * Loads a single store from a JSON file
     * 
     * @return a Store object created from the JSON file
     */
    public static Store loadStoreFromFile(String filePath) throws IOException {
        // Use JsonParser to read the JSON file
        JSONObject storeJson = JsonParser.parseJsonFile(filePath);

        // Extract store properties
        String storeName = storeJson.getString("storeName");
        double latitude = storeJson.getDouble("latitude");
        double longitude = storeJson.getDouble("longitude");
        String foodCategory = storeJson.getString("foodCategory");
        int stars = storeJson.getInt("stars");
        int noOfVotes = storeJson.getInt("noOfVotes");
        String storeLogo = storeJson.getString("storeLogo");
        double totalRevenue = storeJson.optDouble("totalRevenue", 0.0);

        // Process products
        List<Product> products = new ArrayList<>();
        if (storeJson.has("Products")) {
            JSONArray productsArray = storeJson.getJSONArray("Products");
            for (int i = 0; i < productsArray.length(); i++) {
                JSONObject productJson = productsArray.getJSONObject(i);

                String productName = productJson.getString("ProductName");
                String productType = productJson.getString("ProductType");
                int availableAmount = productJson.getInt("Available Amount");
                double price = productJson.getDouble("Price");

                products.add(new Product(productName, productType, availableAmount, price));
            }
        }

        return new Store(storeName, latitude, longitude, foodCategory, stars, noOfVotes, storeLogo, products, totalRevenue);
    }
}

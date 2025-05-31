package utils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import models.Product;
import models.Store;
import enums.PriceCategory;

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
        File directory = new File(directoryPath);

        // Check if directory exists and is actually a directory
        if (!directory.exists() || !directory.isDirectory()) {
            System.err.println("Error: " + directoryPath + " is not a valid directory");
            return stores;
        }

        // Get all JSON files using File class instead of streams
        List<File> jsonFiles = new ArrayList<>();
        findJsonFiles(directory, jsonFiles);

        // Process each JSON file
        for (File jsonFile : jsonFiles) {
            try {
                Store store = loadStoreFromFile(jsonFile.getAbsolutePath());
                if (store != null) {
                    // Add store to the list
                    stores.add(store);
                    System.out.println("Loaded store: " + store.getStoreName());
                }
            } catch (Exception e) {
                System.err.println("Error loading store from " + jsonFile + ": " + e.getMessage());
            }
        }

        return stores;
    }

    /**
     * Helper method to recursively find all JSON files in a directory
     */
    private static void findJsonFiles(File directory, List<File> jsonFiles) {
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile() && file.getName().toLowerCase().endsWith(".json")) {
                    jsonFiles.add(file);
                } else if (file.isDirectory()) {
                    findJsonFiles(file, jsonFiles);
                }
            }
        }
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
        double stars = storeJson.getDouble("stars");
        int noOfVotes = storeJson.getInt("noOfVotes");
        String storeLogo = storeJson.getString("storeLogo");

        // Process products
        List<Product> products = new ArrayList<>();
        if (storeJson.has("products")) {
            JSONArray productsArray = storeJson.getJSONArray("products");
            for (int i = 0; i < productsArray.length(); i++) {
                JSONObject productJson = productsArray.getJSONObject(i);

                String productName = productJson.getString("productName");
                String productType = productJson.getString("productType");
                int availableAmount = productJson.getInt("availableAmount");
                double price = productJson.getDouble("price");

                products.add(new Product(productName, productType, availableAmount, price));
            }
        }

        double totalRevenue = storeJson.optDouble("totalRevenue", 0.0);

        // Handle priceCategory
        String priceCategoryStr = null;
        PriceCategory priceCategory = null;

        try {
            priceCategoryStr = storeJson.getString("priceCategory");

            if (priceCategoryStr != null && !priceCategoryStr.trim().isEmpty()) {
                try {
                    priceCategory = PriceCategory.valueOf(priceCategoryStr.trim());
                    // System.out.println("Loaded priceCategory: " + priceCategory + " for store: " + storeName);
                } catch (IllegalArgumentException e) {
                    System.err.println("Invalid price category '" + priceCategoryStr + "' for store " + storeName + 
                                     ". Valid values are: UNKNOWN, $, $$, $$$");
                    priceCategory = null;
                }
            } else {
                System.out.println("Empty priceCategory for store: " + storeName + ", will be calculated dynamically");
                priceCategory = null;
            }

        } catch (org.json.JSONException e) {
            // Field doesn't exist or is null - this is okay, we'll calculate it dynamically
            System.out.println("No priceCategory field found for store: " + storeName + ", will be calculated dynamically");
            priceCategory = null;
        }

        Store store = new Store(storeName, latitude, longitude, foodCategory, stars, noOfVotes, storeLogo, products, totalRevenue, priceCategory);
        // System.out.println("Successfully created store: " + store.toString() + " from file: " + filePath);
        System.out.println("Successfully created store: " + store.getStoreName() + " from file: " + filePath);

        return store;
    }
}

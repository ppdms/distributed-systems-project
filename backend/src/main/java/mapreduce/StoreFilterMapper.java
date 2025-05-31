package mapreduce;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import enums.PriceCategory;
import models.Product;
import models.Store;

/*
 * StoreFilterMapper is a mapper class that filters stores based on certain criteria.
 * It implements the Mapper interface and processes store data.
 */
public class StoreFilterMapper implements Mapper {
    private static final long serialVersionUID = 1L;
    private Map<String, Object> filterCriteria;

    public StoreFilterMapper(Map<String, Object> filterCriteria) {
        this.filterCriteria = filterCriteria;
    }

    @Override
    public void map(String key, List<String> values, MapContext context) {
        try {
            // Accepting the first value as the store data
            Store store = deserializeStore(values.get(0));
            
            // Check if the store matches the filter criteria
            if (store != null && matchesCriteria(store, filterCriteria)) {
                // Write the store to the context
                context.write("filtered_stores", serializeStore(store));
            }
        } catch (Exception e) {
            System.err.println("Error processing store in mapper: " + e.getMessage());
        }
    }

    /*
     * Checks if the store matches the given criteria.
     */
    private boolean matchesCriteria(Store store, Map<String, Object> criteria) {
        for (Map.Entry<String, Object> entry : criteria.entrySet()) {
            switch (entry.getKey()) {
                case "foodCategory":
                    if (!store.getFoodCategory().equalsIgnoreCase((String) entry.getValue())) {
                        return false;
                    }
                    break;

                case "minStars":
                    double minStars = ((Number) entry.getValue()).doubleValue();
                    if (store.getStars() < minStars) {
                        return false;
                    }
                    break;

                case "maxStars":
                    double maxStars = ((Number) entry.getValue()).doubleValue();
                    if (store.getStars() > maxStars) {
                        return false;
                    }
                    break;

                case "minVotes":
                    int minVotes = ((Number) entry.getValue()).intValue();
                    if (store.getNoOfVotes() < minVotes) {
                        return false;
                    }
                    break;

                case "priceCategory":
                    if (store.getPriceCategory() == null || 
                        !store.getPriceCategory().toString().equalsIgnoreCase((String) entry.getValue())) {
                        return false;
                    }
                    break;

                case "maxDistance":
                    Double userLat = (Double) criteria.get("userLatitude");
                    Double userLon = (Double) criteria.get("userLongitude");
                    if (userLat != null && userLon != null) {
                        double distance = calculateDistance(
                            userLat, userLon, store.getLatitude(), store.getLongitude());
                        if (distance > ((Number) entry.getValue()).doubleValue()) {
                            return false;
                        }
                    }
                    break;
            }
        }
        return true;
    }

    /*
     * Calculates the distance between two geographical points using the Haversine formula.
     */
    private double calculateDistance(double lat1, double lon1, double lat2, double lon2) {
        // Calculate distance with the Haversine formula
        double R = 6371;  // Earth radius in kilometers
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat/2) * Math.sin(dLat/2) +
                   Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * 
                   Math.sin(dLon/2) * Math.sin(dLon/2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1-a));
        return R * c;  // Distance in km
    }

    /*
     * Deserializes a string to a Store object.
     */
    private Store deserializeStore(String data) {
        try {
            // Parse the JSON string to a JSONObject
            JSONObject storeJson = new JSONObject(data);

            // Extract basic store properties
            String storeName = storeJson.getString("storeName");
            double latitude = storeJson.getDouble("latitude");
            double longitude = storeJson.getDouble("longitude");
            String foodCategory = storeJson.getString("foodCategory");
            double stars = storeJson.getDouble("stars");
            int noOfVotes = storeJson.getInt("noOfVotes");
            String storeLogo = storeJson.getString("storeLogo");

            // Extract and create product list if it exists
            List<Product> products = new ArrayList<>();
            if (storeJson.has("products") && !storeJson.isNull("products")) {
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

            String priceCategoryStr = storeJson.optString("priceCategory", null);
            PriceCategory priceCategory = null;
            if (priceCategoryStr != null) {
                try {
                    priceCategory = PriceCategory.valueOf(priceCategoryStr);
                } catch (IllegalArgumentException e) {
                    System.err.println("Invalid price category: " + priceCategoryStr);
                }
            }

            // Create and return the Store object using the updated constructor
            return new Store(storeName, latitude, longitude, foodCategory, stars, noOfVotes, storeLogo, products, totalRevenue, priceCategory);
        } catch (Exception e) {
            System.err.println("Error deserializing store: " + e.getMessage());
            return null;
        }
    }

    /*
     * Serializes a Store object to a string format.
     */
    private String serializeStore(Store store) {
        try {
            JSONObject storeJson = new JSONObject();

            // Only include minimal data: storeName and foodCategory
            storeJson.put("storeName", store.getStoreName());
            storeJson.put("latitude", store.getLatitude());
            storeJson.put("longitude", store.getLongitude());
            storeJson.put("foodCategory", store.getFoodCategory());
            storeJson.put("stars", store.getStars());
            storeJson.put("noOfVotes", store.getNoOfVotes());
            storeJson.put("storeLogo", store.getStoreLogo());

            // Include products if they exist
            if (store.getProducts() != null && !store.getProducts().isEmpty()) {
                JSONArray productsArray = new JSONArray();
                for (Product product : store.getProducts()) {
                    JSONObject productJson = new JSONObject();
                    productJson.put("productName", product.getProductName());
                    productJson.put("productType", product.getProductType());
                    productJson.put("availableAmount", product.getAvailableAmount());
                    productJson.put("price", product.getPrice());
                    productsArray.put(productJson);
                }
                storeJson.put("products", productsArray);
            }

            storeJson.put("totalRevenue", store.getTotalRevenue());
            if (store.getPriceCategory() != null) {
                storeJson.put("priceCategory", store.getPriceCategory().toString());
            }

            String jsonString = storeJson.toString();
            System.out.println("Serialized store '" + store.getStoreName() + "': " + jsonString);

            return jsonString;
        } catch (Exception e) {
            System.err.println("Error serializing store '" + store.getStoreName() + "': " + e.getMessage());
            e.printStackTrace();
            // Return minimal valid JSON instead of empty object
            return "{\"storeName\":\"" + escapeJson(store.getStoreName()) + "\",\"error\":\"serialization_failed\"}";
        }
    }

    /**
     * Helper method to escape JSON strings manually if needed
     */
    private String escapeJson(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\")
                  .replace("\"", "\\\"")
                  .replace("\n", "\\n")
                  .replace("\r", "\\r")
                  .replace("\t", "\\t");
    }
}

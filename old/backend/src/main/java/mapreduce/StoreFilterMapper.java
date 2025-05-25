package mapreduce;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import models.Product;
import models.Store;
import enums.PriceCategory;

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
            if (matchesCriteria(store, filterCriteria)) {
                // Write the store to the context
                context.write("matching_stores", serializeStore(store));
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
                    if (!store.getFoodCategory().equals(entry.getValue())) {
                        return false;
                    }
                    break;
                case "priceCategory":
                    if (store.getPriceCategory() == null || !store.getPriceCategory().equals(entry.getValue())) {
                        return false;
                    }
                    break;
                case "minRating":
                    if (store.getStars() < (Integer)entry.getValue()) {
                        return false;
                    }
                    break;
                case "maxDistance":
                    Double userLat = (Double) criteria.get("userLatitude");
                    Double userLon = (Double) criteria.get("userLongitude");
                    if (userLat != null && userLon != null) {
                        double distance = calculateDistance(
                            userLat, userLon, store.getLatitude(), store.getLongitude());
                        if (distance > (Double)entry.getValue()) {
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
        return R * c;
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
            double stars = storeJson.getInt("stars");
            int noOfVotes = storeJson.getInt("noOfVotes");
            String storeLogo = storeJson.getString("storeLogo");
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

            // Extract and create product list if it exists
            List<Product> products = new ArrayList<>();
            if (storeJson.has("products") && !storeJson.isNull("products")) {
                JSONArray productsArray = storeJson.getJSONArray("products");
                for (int i = 0; i < productsArray.length(); i++) {
                    JSONObject productJson = productsArray.getJSONObject(i);

                    String productName = productJson.getString("productName");
                    String productType = productJson.getString("type");
                    int availableAmount = productJson.getInt("availableAmount");
                    double price = productJson.getDouble("price");

                    products.add(new Product(productName, productType, availableAmount, price));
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

            // Add basic store properties
            storeJson.put("storeName", store.getStoreName());
            storeJson.put("latitude", store.getLatitude());
            storeJson.put("longitude", store.getLongitude());
            storeJson.put("foodCategory", store.getFoodCategory());
            storeJson.put("stars", store.getStars());
            storeJson.put("noOfVotes", store.getNoOfVotes());
            storeJson.put("storeLogo", store.getStoreLogo());
            storeJson.put("totalRevenue", store.getTotalRevenue());
            storeJson.put("priceCategory", store.getPriceCategory());

            // Add products if they exist
            JSONArray productsArray = new JSONArray();
            List<Product> products = store.getProducts();
            if (products != null) {
                for (Product product : products) {
                    JSONObject productJson = new JSONObject();
                    productJson.put("productName", product.getProductName());
                    productJson.put("type", product.getProductType());
                    productJson.put("availableAmount", product.getAvailableAmount());
                    productJson.put("price", product.getPrice());
                    productsArray.put(productJson);
                }
            }
            storeJson.put("products", productsArray);

            return storeJson.toString();
        } catch (Exception e) {
            System.err.println("Error serializing store: " + e.getMessage());
            return "{}";
        }
    }
}

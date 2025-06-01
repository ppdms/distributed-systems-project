package worker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import enums.PriceCategory;
import models.Order;
import models.Product;
import models.Store;

/**
 * Thread-safe in-memory data store for worker servers.
 * Simplifies data management and reduces code duplication.
 */
public class DataStore {
    private final Map<String, Store> stores = new ConcurrentHashMap<>();
    private final Map<String, List<Product>> products = new ConcurrentHashMap<>();
    private final Map<String, List<Order>> orders = new ConcurrentHashMap<>();
    private final Map<String, Object> storeLocks = new ConcurrentHashMap<>();

    /**
     * Add a store to the data store.
     */
    public synchronized boolean addStore(Store store) {
        if (stores.containsKey(store.getStoreName())) {
            return false;
        }

        stores.put(store.getStoreName(), store);
        products.put(store.getStoreName(), new ArrayList<>(store.getProducts()));
        return true;
    }

    /**
     * Update a store with new data.
     */
    public synchronized boolean updateStore(String storeName, Map<String, Object> updates) {
        Store store = stores.get(storeName);
        if (store == null) {
            return false;
        }

        // Update fields if present
        if (updates.containsKey("latitude")) {
            store.setLatitude(((Number) updates.get("latitude")).doubleValue());
        }
        if (updates.containsKey("longitude")) {
            store.setLongitude(((Number) updates.get("longitude")).doubleValue());
        }
        if (updates.containsKey("foodCategory")) {
            store.setFoodCategory((String) updates.get("foodCategory"));
        }
        if (updates.containsKey("stars")) {
            store.setStars(((Number) updates.get("stars")).doubleValue());
        }
        if (updates.containsKey("noOfVotes")) {
            store.setNoOfVotes(((Number) updates.get("noOfVotes")).intValue());
        }

        return true;
    }

    /**
     * Delete a store from the data store.
     */
    public synchronized boolean deleteStore(String storeName) {
        if (!stores.containsKey(storeName)) {
            return false;
        }
        
        stores.remove(storeName);
        products.remove(storeName);
        return true;
    }

    /**
     * Get all stores as a list of maps.
     */
    public List<Map<String, Object>> getAllStores() {
        return stores.values().stream()
            .map(this::storeToMap)
            .collect(Collectors.toList());
    }

    /**
     * Get all stores as raw Store objects.
     */
    public Collection<Store> getAllStoresRaw() {
        return new ArrayList<>(stores.values());
    }

    /**
     * Filter stores based on criteria.
     */
    public List<Map<String, Object>> filterStores(Map<String, Object> criteria) {
        return stores.values().stream()
            .filter(store -> matchesCriteria(store, criteria))
            .map(this::storeToMap)
            .collect(Collectors.toList());
    }

    /**
     * Filter stores based on criteria and return minimal data.
     * Returns only storeName and foodCategory for each matching store.
     */
    public List<Map<String, Object>> filterStoresMinimal(Map<String, Object> criteria) {
        return stores.values().stream()
            .filter(store -> matchesCriteria(store, criteria))
            .map(store -> {
                Map<String, Object> minimalMap = new HashMap<>();
                minimalMap.put("storeName", store.getStoreName());
                minimalMap.put("foodCategory", store.getFoodCategory());
                return minimalMap;
            })
            .collect(Collectors.toList());
    }

    /**
     * Check if store matches filter criteria.
     */
    private boolean matchesCriteria(Store store, Map<String, Object> criteria) {
        if (criteria.containsKey("foodCategory")) {
            String category = (String) criteria.get("foodCategory");
            if (!store.getFoodCategory().equalsIgnoreCase(category)) {
                return false;
            }
        }

        if (criteria.containsKey("minStars")) {
            double minStars = ((Number) criteria.get("minStars")).doubleValue();
            if (store.getStars() < minStars) {
                return false;
            }
        }

        if (criteria.containsKey("priceCategory")) {
            String priceCategory = (String) criteria.get("priceCategory");
            PriceCategory calculatedPriceCategory = calculatePriceCategory(store.getStoreName());
            if (!calculatedPriceCategory.toString().equalsIgnoreCase(priceCategory)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Convert Store to Map representation.
     */
    private Map<String, Object> storeToMap(Store store) {
        Map<String, Object> map = new HashMap<>();
        map.put("storeName", store.getStoreName());
        map.put("latitude", store.getLatitude());
        map.put("longitude", store.getLongitude());
        map.put("foodCategory", store.getFoodCategory());
        map.put("stars", store.getStars());
        map.put("noOfVotes", store.getNoOfVotes());
        map.put("storeLogo", store.getStoreLogo());

        // Add products
        if (store.getProducts() != null && !store.getProducts().isEmpty()) {
            List<Map<String, Object>> productMaps = new ArrayList<>();
            if (store.getProducts() != null) {
                for (Product product : store.getProducts()) {
                    Map<String, Object> productMap = new HashMap<>();
                    productMap.put("productName", product.getProductName());
                    productMap.put("productType", product.getProductType());
                    productMap.put("availableAmount", product.getAvailableAmount());
                    productMap.put("price", product.getPrice());
                    productMaps.add(productMap);
                }
            }
            map.put("products", productMaps);
        }

        map.put("totalRevenue", store.getTotalRevenue());

        // Calculate priceCategory dynamically based on product prices
        PriceCategory priceCategory = calculatePriceCategory(store.getStoreName());
        if (priceCategory != null) {
            map.put("priceCategory", priceCategory.toString());
        }

        return map;
    }

    /**
     * Get count of stores.
     */
    public int getStoreCount() {
        return stores.size();
    }

    /**
     * Check if data store is empty.
     */
    public boolean isEmpty() {
        return stores.isEmpty();
    }

    /**
     * Get a specific store by name.
     */
    public Map<String, Object> getStore(String storeName) {
        Store store = stores.get(storeName);
        if (store == null) {
            return null;
        }
        return storeToMapWithProducts(store);
    }

    /**
     * Convert Store to Map representation with full product details.
     */
    private Map<String, Object> storeToMapWithProducts(Store store) {
        Map<String, Object> map = new HashMap<>();
        map.put("storeName", store.getStoreName());
        map.put("latitude", store.getLatitude());
        map.put("longitude", store.getLongitude());
        map.put("foodCategory", store.getFoodCategory());
        map.put("stars", store.getStars());
        map.put("noOfVotes", store.getNoOfVotes());
        map.put("storeLogo", store.getStoreLogo());

        // Add full product details
        List<Map<String, Object>> productMaps = new ArrayList<>();
        if (store.getProducts() != null) {
            for (Product product : store.getProducts()) {
                Map<String, Object> productMap = new HashMap<>();
                productMap.put("productName", product.getProductName());
                productMap.put("productType", product.getProductType());
                productMap.put("availableAmount", product.getAvailableAmount());
                productMap.put("price", product.getPrice());
                productMaps.add(productMap);
            }
        }
        map.put("products", productMaps);

        map.put("totalRevenue", store.getTotalRevenue());
        // Calculate priceCategory dynamically based on product prices
        PriceCategory priceCategory = calculatePriceCategory(store.getStoreName());
        map.put("priceCategory", priceCategory.toString());

        return map;
    }

    /**
     * Process an order by checking product availability and updating quantities.
     * Synchronized per store to prevent race conditions on inventory.
     */
    public String processOrder(Order order) {
        // Synchronize on the store to prevent concurrent modifications
        // while allowing orders for different stores to process in parallel
        String storeId = order.getStoreId();
        synchronized (getStoreLock(storeId)) {
            try {
                return processOrderInternal(order);
            } catch (Exception e) {
                System.err.println("Error processing order for store " + storeId + ": " + e.getMessage());
                e.printStackTrace();
                return "Internal error processing order: " + e.getMessage();
            }
        }
    }
    
    /**
     * Get a lock object for the specific store to enable per-store synchronization.
     */
    private Object getStoreLock(String storeId) {
        return storeLocks.computeIfAbsent(storeId, k -> new Object());
    }
    
    /**
     * Internal order processing logic with inventory safety.
     */
    private String processOrderInternal(Order order) {
        String storeId = order.getStoreId();

        // Validate store exists
        Store store = stores.get(storeId);
        if (store == null) {
            return "Store not found: " + storeId;
        }

        // Get store products from both sources for consistency
        List<Product> storeProducts = products.get(storeId);
        List<Product> storeObjectProducts = store.getProducts();

        // If products map is empty but store object has products, sync them
        if ((storeProducts == null || storeProducts.isEmpty()) && storeObjectProducts != null && !storeObjectProducts.isEmpty()) {
            products.put(storeId, new ArrayList<>(storeObjectProducts));
            storeProducts = products.get(storeId);
        }

        if (storeProducts == null || storeProducts.isEmpty()) {
            return "No products available for store: " + storeId;
        }

        // Create a map for quick product lookup
        Map<String, Product> productMap = new HashMap<>();
        for (Product product : storeProducts) {
            productMap.put(product.getProductName(), product);
        }

        // Check product availability
        for (Order.OrderItem item : order.getItems()) {
            Product product = productMap.get(item.getProductName());

            if (product == null) {
                return "Product not available: " + item.getProductName();
            }

            if (product.getAvailableAmount() < item.getQuantity()) {
                return "Insufficient quantity for product: " + item.getProductName() + 
                       " (available: " + product.getAvailableAmount() + ", requested: " + item.getQuantity() + ")";
            }
        }

        // Update product quantities
        List<Product> updatedProducts = new ArrayList<>();
        for (Product product : storeProducts) {
            Product updatedProduct = product;

            for (Order.OrderItem item : order.getItems()) {
                if (product.getProductName().equals(item.getProductName())) {
                    // Create new product with updated quantity
                    updatedProduct = new Product(
                        product.getProductName(),
                        product.getProductType(),
                        product.getAvailableAmount() - item.getQuantity(),
                        product.getPrice()
                    );
                    break;
                }
            }

            updatedProducts.add(updatedProduct);
        }

        // Update the products list
        products.put(storeId, updatedProducts);

        // Also update the store object's product list to keep them in sync
        store.getProducts().clear();
        store.getProducts().addAll(updatedProducts);

        // Update store revenue
        store.addRevenue(order.getTotalAmount());

        // Store the order
        orders.computeIfAbsent(storeId, k -> new ArrayList<>()).add(order);

        return null;  // Success
    }

    /**
     * Get all orders for analytics.
     */
    public List<Order> getAllOrders() {
        List<Order> allOrders = new ArrayList<>();
        for (List<Order> storeOrders : orders.values()) {
            allOrders.addAll(storeOrders);
        }
        return allOrders;
    }

    /**
     * Calculate price category for a store based on average product prices.
     * This matches the logic from the old implementation.
     */
    public PriceCategory calculatePriceCategory(String storeName) {
        List<Product> storeProducts = products.get(storeName);
        if (storeProducts == null || storeProducts.isEmpty()) {
            return PriceCategory.UNKNOWN;  // Default for stores with no products
        }

        double sum = 0;
        int count = 0;
        for (Product product : storeProducts) {
            // Only consider products with positive available amount (active products)
            if (product.getAvailableAmount() > 0) {
                sum += product.getPrice();
                count++;
            }
        }

        if (count == 0) {
            return PriceCategory.UNKNOWN;  // Default if no active products
        }

        double averagePrice = sum / count;
        if (averagePrice <= 5.0) {
            return PriceCategory.$;
        } else if (averagePrice <= 15.0) {
            return PriceCategory.$$;
        } else {
            return PriceCategory.$$$;
        }
    }

    /**
     * Add a product to a store.
     */
    public synchronized boolean addProduct(String storeName, String productName, String productType, int availableAmount, double price) {
        // Check if store exists
        if (!stores.containsKey(storeName)) {
            return false;
        }

        // Get store's product list
        List<Product> storeProducts = products.get(storeName);
        if (storeProducts == null) {
            storeProducts = new ArrayList<>();
            products.put(storeName, storeProducts);
        }

        // Check if product already exists
        for (Product product : storeProducts) {
            if (product.getProductName().equals(productName)) {
                return false;  // Product already exists
            }
        }

        // Add new product
        Product newProduct = new Product(productName, productType, availableAmount, price);
        storeProducts.add(newProduct);

        // Also add to the store's product list
        Store store = stores.get(storeName);
        store.getProducts().add(newProduct);

        return true;
    }

    /**
     * Update a product in a store.
     */
    public synchronized boolean updateProduct(String storeName, String productName, String newType, Integer newAmount, Double newPrice) {
        // Check if store exists
        if (!stores.containsKey(storeName)) {
            return false;
        }

        // Get store's product list
        List<Product> storeProducts = products.get(storeName);
        if (storeProducts == null) {
            return false;
        }

        // Find and update the product
        for (int i = 0; i < storeProducts.size(); i++) {
            Product product = storeProducts.get(i);
            if (product.getProductName().equals(productName)) {
                // Update fields if new values are provided
                if (newType != null) {
                    product.setProductType(newType);
                }
                if (newAmount != null) {
                    product.setAvailableAmount(newAmount);
                }
                if (newPrice != null) {
                    product.setPrice(newPrice);
                }

                // Also update in the store's product list
                Store store = stores.get(storeName);
                List<Product> storeProductList = store.getProducts();
                for (int j = 0; j < storeProductList.size(); j++) {
                    if (storeProductList.get(j).getProductName().equals(productName)) {
                        storeProductList.set(j, product);
                        break;
                    }
                }

                return true;
            }
        }

        return false;  // Product not found
    }

    /**
     * Remove a product from a store.
     */
    public synchronized boolean removeProduct(String storeName, String productName) {
        // Check if store exists
        if (!stores.containsKey(storeName)) {
            return false;
        }

        // Get store's product list
        List<Product> storeProducts = products.get(storeName);
        if (storeProducts == null) {
            return false;
        }

        // Find and remove the product
        for (int i = 0; i < storeProducts.size(); i++) {
            Product product = storeProducts.get(i);
            if (product.getProductName().equals(productName)) {
                storeProducts.remove(i);

                // Also remove from the store's product list
                Store store = stores.get(storeName);
                List<Product> storeProductList = store.getProducts();
                storeProductList.removeIf(p -> p.getProductName().equals(productName));

                return true;
            }
        }

        return false;  // Product not found
    }
}

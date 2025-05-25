package worker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import models.Product;
import models.Store;

/**
 * Thread-safe in-memory data store for worker servers.
 * Simplifies data management and reduces code duplication.
 */
public class DataStore {
    private final Map<String, Store> stores = new ConcurrentHashMap<>();
    private final Map<String, List<Product>> products = new ConcurrentHashMap<>();
    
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
            if (!store.getPriceCategory().toString().equalsIgnoreCase(priceCategory)) {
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
        map.put("priceCategory", store.getPriceCategory().toString());
        map.put("productCount", store.getProducts().size());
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
} 
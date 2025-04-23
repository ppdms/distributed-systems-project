package mapreduce;

import models.Store;
import java.util.List;
import java.util.Map;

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
        // Implementation of deserialization
    }

    /*
     * Serializes a Store object to a string format.
     * This is a placeholder method and should be implemented
     * according to the serialization format used in the project.
     */
    private String serializeStore(Store store) {
        // Implementation of serialization
    }
}

package utils;

import java.util.Map;

/**
 * Utility class for sales calculations to avoid code duplication.
 */
public class SalesCalculator {
    
    /**
     * Calculate total sales from a map of category sales.
     * 
     * @param categorySales Map of category name to sales amount
     * @return Total sales across all categories
     */
    public static double calculateTotalSales(Map<String, Double> categorySales) {
        return categorySales.values().stream().mapToDouble(Double::doubleValue).sum();
    }
    
    /**
     * Calculate total items from a map of category quantities.
     * 
     * @param categoryQuantities Map of category name to quantity
     * @return Total items across all categories
     */
    public static int calculateTotalItems(Map<String, Integer> categoryQuantities) {
        return categoryQuantities.values().stream().mapToInt(Integer::intValue).sum();
    }
} 
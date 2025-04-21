package main.java;

import java.util.HashMap;
import java.util.Map;

public class ReportGenerator {

    private Map<String, Integer> salesData;

    public ReportGenerator() {
        salesData = new HashMap<>();
    }

    public void addSale(String storeName, int amount) {
        salesData.put(storeName, salesData.getOrDefault(storeName, 0) + amount);
    }

    public void generateReportByStore() {
        System.out.println("Sales Report by Store:");
        for (Map.Entry<String, Integer> entry : salesData.entrySet()) {
            System.out.println(entry.getKey() + ": " + entry.getValue());
        }
    }

    public void generateReportByProductCategory(String category) {
        System.out.println("Sales Report for Category: " + category);
        // Logic to filter and display sales by product category can be added here
    }

    public void generateTotalSalesReport() {
        int totalSales = salesData.values().stream().mapToInt(Integer::intValue).sum();
        System.out.println("Total Sales: " + totalSales);
    }
}

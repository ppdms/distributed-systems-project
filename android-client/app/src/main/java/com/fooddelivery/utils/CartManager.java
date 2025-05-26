package com.fooddelivery.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CartManager {
    private static CartManager instance;
    private List<Map<String, Object>> cartItems;

    private CartManager() {
        cartItems = new ArrayList<>();
    }

    public static synchronized CartManager getInstance() {
        if (instance == null) {
            instance = new CartManager();
        }
        return instance;
    }

    /**
     * Add an item to the cart
     */
    public void addItem(String productName, double price, int quantity) {
        // Check if item already exists in cart
        for (Map<String, Object> item : cartItems) {
            if (productName.equals(item.get("productName"))) {
                // Update existing item quantity
                int currentQty = (Integer) item.get("quantity");
                item.put("quantity", currentQty + quantity);
                return;
            }
        }

        // Add new item to cart
        Map<String, Object> newItem = new HashMap<>();
        newItem.put("productName", productName);
        newItem.put("price", price);
        newItem.put("quantity", quantity);
        cartItems.add(newItem);
    }

    /**
     * Remove an item from the cart
     */
    public void removeItem(String productName) {
        cartItems.removeIf(item -> productName.equals(item.get("productName")));
    }

    /**
     * Update item quantity
     */
    public void updateItemQuantity(String productName, int newQuantity) {
        if (newQuantity <= 0) {
            removeItem(productName);
            return;
        }

        for (Map<String, Object> item : cartItems) {
            if (productName.equals(item.get("productName"))) {
                item.put("quantity", newQuantity);
                break;
            }
        }
    }

    /**
     * Get all cart items
     */
    public List<Map<String, Object>> getCartItems() {
        return new ArrayList<>(cartItems);
    }

    /**
     * Get total price
     */
    public double getTotalPrice() {
        double total = 0.0;
        for (Map<String, Object> item : cartItems) {
            double price = ((Number) item.get("price")).doubleValue();
            int quantity = (Integer) item.get("quantity");
            total += price * quantity;
        }
        return total;
    }

    /**
     * Get total item count
     */
    public int getTotalItemCount() {
        int count = 0;
        for (Map<String, Object> item : cartItems) {
            count += (Integer) item.get("quantity");
        }
        return count;
    }

    /**
     * Clear all items from cart
     */
    public void clearCart() {
        cartItems.clear();
    }
}

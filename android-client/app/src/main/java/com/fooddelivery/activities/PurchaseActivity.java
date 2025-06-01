package com.fooddelivery.activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.ProductAdapter;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.network.ApiClient;
import com.fooddelivery.utils.CartManager;
import models.Order;
import models.Order.OrderItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PurchaseActivity extends AppCompatActivity {
    private ListView listViewStores, listViewProducts;
    private TextView tvSelectedStore, tvOrderTotal;
    private Button btnProceedToOrder, btnSubmitOrder;

    private StoreAdapter storeAdapter;
    private ProductAdapter productAdapter;
    private ApiClient apiClient;

    private String selectedStoreName;
    private CartManager cartManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_purchase);

        initViews();
        apiClient = ApiClient.getInstance();
        cartManager = CartManager.getInstance();

        loadStores();
        setupListeners();
        updateOrderTotal();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Refresh cart totals when returning from CartActivity
        updateOrderTotal();
    }

    /**
     * Initializes the views used in this activity.
     */
    private void initViews() {
        listViewStores = findViewById(R.id.list_view_stores);
        listViewProducts = findViewById(R.id.list_view_products);
        tvSelectedStore = findViewById(R.id.tv_selected_store);
        tvOrderTotal = findViewById(R.id.tv_order_total);
        btnProceedToOrder = findViewById(R.id.btn_proceed_to_order);
        btnSubmitOrder = findViewById(R.id.btn_submit_order);
    }


    /**
     * Loads the list of stores from the API and sets up the store adapter.
     */
    private void loadStores() {
        apiClient.getAllStores().thenAccept(stores -> {
            runOnUiThread(() -> {
                if (stores != null) {
                    storeAdapter = new StoreAdapter(this, stores);
                    listViewStores.setAdapter(storeAdapter);

                    storeAdapter.setOnStoreClickListener(store -> {
                        selectedStoreName = (String) store.get("storeName");
                        tvSelectedStore.setText("Selected: " + selectedStoreName);
                        loadProducts(selectedStoreName);
                    });
                } else {
                    Toast.makeText(this, "Failed to load stores", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * Loads products for the selected store and sets up the product adapter.
     */
    private void loadProducts(String storeName) {
        apiClient.getStore(storeName).thenAccept(storeData -> {
            runOnUiThread(() -> {
                if (storeData != null) {
                    List<Map<String, Object>> products = (List<Map<String, Object>>) storeData.get("products");
                    if (products != null && !products.isEmpty()) {
                        productAdapter = new ProductAdapter(this, products);
                        listViewProducts.setAdapter(productAdapter);

                        productAdapter.setOnProductClickListener(product -> showAddToCartDialog(product));

                        btnProceedToOrder.setEnabled(true);
                    } else {
                        Toast.makeText(this, "No products available in this store", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(this, "Failed to load store details", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * Shows a dialog to add a product to the cart.
     */
    private void showAddToCartDialog(Map<String, Object> product) {
        String productName = (String) product.get("productName");
        double price = ((Number) product.get("price")).doubleValue();
        int availableAmount = ((Number) product.get("availableAmount")).intValue();

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Add to Cart");
        builder.setMessage(String.format("%s\nPrice: $%.2f\nAvailable: %d", 
            productName, price, availableAmount));

        // Create quantity input
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Enter quantity");
        builder.setView(input);

        builder.setPositiveButton("Add", (dialog, which) -> {
            try {
                int quantity = Integer.parseInt(input.getText().toString());
                if (quantity > 0 && quantity <= availableAmount) {
                    cartManager.addItem(productName, price, quantity);
                    updateOrderTotal();
                    Toast.makeText(this, "Added to cart", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Invalid quantity", Toast.LENGTH_SHORT).show();
                }
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Please enter a valid number", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    /**
     * Updates the total amount and item count in the order summary.
     */
    private void updateOrderTotal() {
        double totalAmount = cartManager.getTotalPrice();
        int itemCount = cartManager.getTotalItemCount();
        tvOrderTotal.setText(String.format("Total: $%.2f (%d items)", totalAmount, itemCount));
        btnSubmitOrder.setEnabled(itemCount > 0);
        
        // Update the proceed button state
        btnProceedToOrder.setEnabled(selectedStoreName != null);
    }

    /**
     * Sets up listeners for buttons and other UI elements.
     */
    private void setupListeners() {
        btnProceedToOrder.setOnClickListener(v -> openCartEditor());
        btnSubmitOrder.setOnClickListener(v -> submitOrder());
    }

    /**
     * Opens the cart editor to review and modify items before ordering.
     */
    private void openCartEditor() {
        Intent intent = new Intent(this, CartActivity.class);
        startActivity(intent);
    }

    /**
     * Submits the order to the server.
     */
    private void submitOrder() {
        List<Map<String, Object>> cartItems = cartManager.getCartItems();
        
        if (selectedStoreName == null || cartItems.isEmpty()) {
            Toast.makeText(this, "Please select a store and add items to cart", Toast.LENGTH_SHORT).show();
            return;
        }

        // Convert cart items to OrderItems
        List<OrderItem> orderItems = new ArrayList<>();
        for (Map<String, Object> cartItem : cartItems) {
            String productName = (String) cartItem.get("productName");
            int quantity = (Integer) cartItem.get("quantity");
            double price = ((Number) cartItem.get("price")).doubleValue();
            orderItems.add(new OrderItem(productName, quantity, price));
        }

        double totalAmount = cartManager.getTotalPrice();
        String orderId = UUID.randomUUID().toString();
        String customerId = "androidUser";
        Order order = new Order(orderId, customerId, selectedStoreName, orderItems, totalAmount);

        // Debug: Log order details before submission
        android.util.Log.d("PurchaseActivity", "Submitting order:");
        android.util.Log.d("PurchaseActivity", "  Store: " + selectedStoreName);
        android.util.Log.d("PurchaseActivity", "  Items: " + orderItems.size());
        android.util.Log.d("PurchaseActivity", "  Total: $" + totalAmount);

        apiClient.submitOrder(order).thenAccept(response -> {
            runOnUiThread(() -> {
                if ("OK".equals(response.getStatus())) {
                    // Clear cart on successful order
                    cartManager.clearCart();
                    updateOrderTotal();
                    
                    Toast.makeText(this, "Order submitted successfully! Order ID: " + response.getData(), 
                        Toast.LENGTH_LONG).show();
                    finish();  // Return to main activity
                } else {
                    // Enhanced error reporting
                    String errorDetails = String.format("Order failed:\nError: %s\nStore: %s\nItems: %d\nTotal: $%.2f", 
                        response.getMessage(), selectedStoreName, orderItems.size(), totalAmount);
                    android.util.Log.e("PurchaseActivity", errorDetails);
                    Toast.makeText(this, "Order failed: " + response.getMessage(), 
                        Toast.LENGTH_LONG).show();
                }
            });
        }).exceptionally(throwable -> {
            runOnUiThread(() -> {
                String networkError = "Network error: " + throwable.getMessage();
                android.util.Log.e("PurchaseActivity", networkError, throwable);
                Toast.makeText(this, networkError, Toast.LENGTH_LONG).show();
            });
            return null;
        });
    }
}

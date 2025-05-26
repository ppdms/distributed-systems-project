package com.fooddelivery.activities;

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
    private List<OrderItem> orderItems;
    private double totalAmount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_purchase);

        initViews();
        apiClient = ApiClient.getInstance();
        orderItems = new ArrayList<>();

        loadStores();
        setupListeners();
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
                    OrderItem item = new OrderItem(productName, quantity, price);
                    orderItems.add(item);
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
        totalAmount = orderItems.stream()
            .mapToDouble(item -> item.getPrice() * item.getQuantity())
            .sum();
        tvOrderTotal.setText(String.format("Total: $%.2f (%d items)", totalAmount, orderItems.size()));
        btnSubmitOrder.setEnabled(!orderItems.isEmpty());
    }

    /**
     * Sets up listeners for buttons and other UI elements.
     */
    private void setupListeners() {
        btnSubmitOrder.setOnClickListener(v -> submitOrder());
    }

    /**
     * Submits the order to the server.
     */
    private void submitOrder() {
        if (selectedStoreName == null || orderItems.isEmpty()) {
            Toast.makeText(this, "Please select a store and add items", Toast.LENGTH_SHORT).show();
            return;
        }

        String orderId = UUID.randomUUID().toString();
        String customerId = "androidUser";
        Order order = new Order(orderId, customerId, selectedStoreName, orderItems, totalAmount);

        apiClient.submitOrder(order).thenAccept(response -> {
            runOnUiThread(() -> {
                if ("OK".equals(response.getStatus())) {
                    Toast.makeText(this, "Order submitted successfully! Order ID: " + response.getData(), 
                        Toast.LENGTH_LONG).show();
                    finish();  // Return to main activity
                } else {
                    Toast.makeText(this, "Order failed: " + response.getMessage(), 
                        Toast.LENGTH_LONG).show();
                }
            });
        });
    }
}

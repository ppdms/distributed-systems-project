package com.fooddelivery.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Toast;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.CartAdapter;
import com.fooddelivery.utils.CartManager;

import java.util.List;
import java.util.Map;

public class CartActivity extends AppCompatActivity {

    private ListView cartListView;
    private Button checkoutButton;
    private TextView totalPrice;
    private CartAdapter cartAdapter;
    private CartManager cartManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cart);

        cartManager = CartManager.getInstance();
        initViews();
        loadCartItems();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Refresh cart when returning to this activity
        loadCartItems();
    }

    /**
     * Initialize views and set up listeners
     */
    private void initViews() {
        cartListView = findViewById(R.id.cart_list_view);
        checkoutButton = findViewById(R.id.checkout_button);
        totalPrice = findViewById(R.id.total_price);

        checkoutButton.setOnClickListener(v -> proceedToCheckout());
    }

    /**
     * Load cart items dynamically from CartManager
     */
    private void loadCartItems() {
        List<Map<String, Object>> items = cartManager.getCartItems();

        if (cartAdapter == null) {
            cartAdapter = new CartAdapter(this, items);
            cartListView.setAdapter(cartAdapter);

            // Set up item quantity change listener
            cartAdapter.setOnQuantityChangeListener((productName, newQuantity) -> {
                cartManager.updateItemQuantity(productName, newQuantity);
                updateTotalPrice();
                cartAdapter.notifyDataSetChanged();
            });
        } else {
            cartAdapter.updateItems(items);
        }

        updateTotalPrice();
    }

    /**
     * Updates the total price displayed in the cart.
     */
    private void updateTotalPrice() {
        double total = cartManager.getTotalPrice();
        int itemCount = cartManager.getTotalItemCount();

        totalPrice.setText(String.format("Total: $%.2f (%d items)", total, itemCount));

        // Enable/disable checkout button based on cart contents
        checkoutButton.setEnabled(itemCount > 0);
    }

    /**
     * Handles the checkout process.
     */
    private void proceedToCheckout() {
        List<Map<String, Object>> cartItems = cartManager.getCartItems();
        
        if (cartItems.isEmpty()) {
            Toast.makeText(this, "Your cart is empty!", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, 
                String.format("Proceeding to checkout - %d items, Total: $%.2f", 
                    cartManager.getTotalItemCount(), 
                    cartManager.getTotalPrice()), 
                Toast.LENGTH_LONG).show();

            Intent intent = new Intent(this, PurchaseActivity.class);
            startActivity(intent);
        }
    }
}

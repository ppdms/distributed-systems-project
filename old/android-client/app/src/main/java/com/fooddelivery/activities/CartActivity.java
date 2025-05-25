package com.fooddelivery.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.ProductAdapter;
import com.fooddelivery.models.Product;

import java.util.ArrayList;

public class CartActivity extends AppCompatActivity {

    private ListView cartListView;
    private Button checkoutButton;
    private ArrayList<Product> cartItems;
    private ProductAdapter productAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cart);

        cartListView = findViewById(R.id.cartListView);
        checkoutButton = findViewById(R.id.checkoutButton);
        cartItems = new ArrayList<>();

        // Initialize the adapter and set it to the ListView
        productAdapter = new ProductAdapter(this, cartItems);
        cartListView.setAdapter(productAdapter);

        // Load cart items (this could be from a local database or passed from another activity)
        loadCartItems();

        // Set up the checkout button click listener
        checkoutButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                proceedToCheckout();
            }
        });
    }

    private void loadCartItems() {
        // Load items into cartItems (this is just a placeholder)
        // In a real application, you would retrieve this data from a database or API
        // Example: cartItems.add(new Product("Pizza", 10.0, 1));
        productAdapter.notifyDataSetChanged();
    }

    private void proceedToCheckout() {
        if (cartItems.isEmpty()) {
            Toast.makeText(this, "Your cart is empty!", Toast.LENGTH_SHORT).show();
        } else {
            // Proceed to checkout (this could involve starting a new activity)
            Intent intent = new Intent(this, CheckoutActivity.class);
            startActivity(intent);
        }
    }
}
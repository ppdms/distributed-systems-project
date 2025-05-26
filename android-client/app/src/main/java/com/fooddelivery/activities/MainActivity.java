package com.fooddelivery.activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.network.ApiClient;

public class MainActivity extends AppCompatActivity {

    /**
     * Main activity for the Food Delivery application.
     * This activity serves as the entry point and provides options to navigate to different functionalities.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Button btnFilterStores = findViewById(R.id.btn_filter_stores);
        Button btnPurchase = findViewById(R.id.btn_purchase);
        Button btnListStores = findViewById(R.id.btn_list_stores);

        btnFilterStores.setOnClickListener(v -> {
            Intent intent = new Intent(this, FilterStoresActivity.class);
            startActivity(intent);
        });

        btnPurchase.setOnClickListener(v -> {
            Intent intent = new Intent(this, PurchaseActivity.class);
            startActivity(intent);
        });

        btnListStores.setOnClickListener(v -> {
            Intent intent = new Intent(this, StoreListActivity.class);
            startActivity(intent);
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ApiClient.getInstance().shutdown();
    }
}

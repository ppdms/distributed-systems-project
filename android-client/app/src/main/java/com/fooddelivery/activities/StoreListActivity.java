package com.fooddelivery.activities;

import android.os.Bundle;
import android.widget.ListView;
import android.widget.Toast;
import android.util.Log;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.network.ApiClient;

public class StoreListActivity extends AppCompatActivity {
    private static final String TAG = "StoreListActivity";

    private ListView listViewStores;
    private StoreAdapter storeAdapter;
    private ApiClient apiClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_store_list);

        Log.d(TAG, "StoreListActivity onCreate started");

        listViewStores = findViewById(R.id.list_view_stores);
        if (listViewStores == null) {
            Log.e(TAG, "ERROR: ListView with ID 'list_view_stores' not found in layout!");
            Toast.makeText(this, "UI Error: ListView not found", Toast.LENGTH_LONG).show();
            finish();  // Close activity if ListView not found
            return;
        }

        apiClient = ApiClient.getInstance();
        loadStores();
    }

    /**
     * Loads the list of stores from the API and sets up the adapter for the ListView.
     */
    private void loadStores() {
        Log.d(TAG, "Loading stores from API...");

        apiClient.getAllStores().thenAccept(stores -> {
            Log.d(TAG, "API response received. Stores count: " + (stores != null ? stores.size() : "null"));

            runOnUiThread(() -> {
                try {
                    if (stores != null && !stores.isEmpty()) {
                        Log.d(TAG, "Setting up adapter with " + stores.size() + " stores");

                        storeAdapter = new StoreAdapter(this, stores);
                        listViewStores.setAdapter(storeAdapter);

                        storeAdapter.setOnStoreClickListener(store -> {
                            String storeName = (String) store.get("storeName");
                            Toast.makeText(this, "Selected: " + storeName, Toast.LENGTH_SHORT).show();
                        });

                        Toast.makeText(this, "Loaded " + stores.size() + " stores", Toast.LENGTH_SHORT).show();
                    } else {
                        Log.w(TAG, "No stores received from API");
                        Toast.makeText(this, "No stores available", Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error setting up store list UI: " + e.getMessage(), e);
                    Toast.makeText(this, "UI Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }).exceptionally(throwable -> {
            Log.e(TAG, "Failed to load stores from API: " + throwable.getMessage(), throwable);
            
            runOnUiThread(() -> {
                Toast.makeText(this, "Network Error: " + throwable.getMessage(), Toast.LENGTH_LONG).show();
            });
            return null;
        });
    }
}

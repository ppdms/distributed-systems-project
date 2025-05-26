package com.fooddelivery.activities;

import android.os.Bundle;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.network.ApiClient;

public class StoreListActivity extends AppCompatActivity {
    private ListView listViewStores;
    private StoreAdapter storeAdapter;
    private ApiClient apiClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_store_list);

        listViewStores = findViewById(R.id.list_view_stores);
        apiClient = ApiClient.getInstance();

        loadStores();
    }

    /**
     * Loads the list of stores from the API and sets up the adapter for the ListView.
     */
    private void loadStores() {
        apiClient.getAllStores().thenAccept(stores -> {
            runOnUiThread(() -> {
                if (stores != null) {
                    storeAdapter = new StoreAdapter(this, stores);
                    listViewStores.setAdapter(storeAdapter);

                    storeAdapter.setOnStoreClickListener(store -> {
                        Toast.makeText(this, "Store: " + store.get("storeName"), Toast.LENGTH_SHORT).show();
                        // You can add navigation to store details here
                    });
                } else {
                    Toast.makeText(this, "Failed to load stores", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }
}

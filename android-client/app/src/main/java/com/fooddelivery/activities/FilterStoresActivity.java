package com.fooddelivery.activities;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.network.ApiClient;
import enums.PriceCategory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FilterStoresActivity extends AppCompatActivity {
    private EditText etFoodCategory, etMinStars, etMaxStars, etMinVotes;
    private Spinner spinnerPriceCategory;
    private Button btnApplyFilter;
    private ListView listViewStores;
    private StoreAdapter storeAdapter;
    private ApiClient apiClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_filter_stores);

        initViews();
        apiClient = ApiClient.getInstance();

        btnApplyFilter.setOnClickListener(v -> applyFilters());

        // Load all stores initially
        loadAllStores();
    }

    /**
     * Initializes the views used in this activity.
     */
    private void initViews() {
        etFoodCategory = findViewById(R.id.et_food_category);
        etMinStars = findViewById(R.id.et_min_stars);
        etMaxStars = findViewById(R.id.et_max_stars);
        etMinVotes = findViewById(R.id.et_min_votes);
        spinnerPriceCategory = findViewById(R.id.spinner_price_category);
        btnApplyFilter = findViewById(R.id.btn_apply_filter);
        listViewStores = findViewById(R.id.list_view_stores);
    }

    /**
     * Loads all stores and populates the ListView.
     */
    private void loadAllStores() {
        apiClient.getAllStores().thenAccept(stores -> {
            runOnUiThread(() -> {
                if (stores != null) {
                    storeAdapter = new StoreAdapter(this, stores);
                    listViewStores.setAdapter(storeAdapter);
                } else {
                    Toast.makeText(this, "Failed to load stores", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * Applies filters based on user input and updates the store list.
     */
    private void applyFilters() {
        Map<String, Object> criteria = new HashMap<>();

        // Add filters based on user input
        String foodCategory = etFoodCategory.getText().toString().trim();
        if (!foodCategory.isEmpty()) {
            criteria.put("foodCategory", foodCategory);
        }

        String minStarsStr = etMinStars.getText().toString().trim();
        if (!minStarsStr.isEmpty()) {
            try {
                double minStars = Double.parseDouble(minStarsStr);
                criteria.put("minStars", minStars);
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid minimum stars value", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        String maxStarsStr = etMaxStars.getText().toString().trim();
        if (!maxStarsStr.isEmpty()) {
            try {
                double maxStars = Double.parseDouble(maxStarsStr);
                criteria.put("maxStars", maxStars);
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid maximum stars value", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        String minVotesStr = etMinVotes.getText().toString().trim();
        if (!minVotesStr.isEmpty()) {
            try {
                int minVotes = Integer.parseInt(minVotesStr);
                criteria.put("minVotes", minVotes);
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid minimum votes value", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        // Handle price category from spinner
        int selectedPosition = spinnerPriceCategory.getSelectedItemPosition();
        if (selectedPosition > 0) {  // 0 is "Select Price Category"
            PriceCategory[] categories = {PriceCategory.$, PriceCategory.$$, PriceCategory.$$$};
            criteria.put("priceCategory", categories[selectedPosition - 1].toString());
        }

        // Apply filters
        apiClient.filterStores(criteria).thenAccept(filteredStores -> {
            runOnUiThread(() -> {
                if (filteredStores != null) {
                    storeAdapter = new StoreAdapter(this, filteredStores);
                    listViewStores.setAdapter(storeAdapter);
                    Toast.makeText(this, "Found " + filteredStores.size() + " stores", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Failed to filter stores", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }
}

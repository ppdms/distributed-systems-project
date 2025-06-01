package com.fooddelivery.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import android.widget.ArrayAdapter;

import com.fooddelivery.R;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.network.ApiClient;
import com.fooddelivery.utils.LocationUtils;
import enums.PriceCategory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FilterStoresActivity extends AppCompatActivity {
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1000;
    
    private EditText etFoodCategory, etMinStars, etMaxStars, etMinVotes, etMaxDistance;
    private Spinner spinnerPriceCategory;
    private Button btnApplyFilter, btnUseCurrentLocation, btnClearFilters, btnShowMap;
    private ListView listViewStores;
    private StoreAdapter storeAdapter;
    private ApiClient apiClient;
    private Location currentLocation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_filter_stores);

        initViews();
        apiClient = ApiClient.getInstance();

        btnApplyFilter.setOnClickListener(v -> applyFilters());
        btnUseCurrentLocation.setOnClickListener(v -> getCurrentLocation());
        btnClearFilters.setOnClickListener(v -> clearAllFilters());
        btnShowMap.setOnClickListener(v -> showMap());

        // Get initial location
        getCurrentLocation();
        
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
        etMaxDistance = findViewById(R.id.et_max_distance);
        spinnerPriceCategory = findViewById(R.id.spinner_price_category);
        btnApplyFilter = findViewById(R.id.btn_apply_filter);
        btnUseCurrentLocation = findViewById(R.id.btn_use_current_location);
        btnClearFilters = findViewById(R.id.btn_clear_filters);
        btnShowMap = findViewById(R.id.btn_show_map);
        listViewStores = findViewById(R.id.list_view_stores);
        
        // Set up price category spinner
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this,
                R.array.price_categories, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerPriceCategory.setAdapter(adapter);
    }

    /**
     * Loads all stores and populates the ListView.
     */
    private void loadAllStores() {
        apiClient.getAllStores().thenAccept(stores -> {
            runOnUiThread(() -> {
                if (stores != null) {
                    storeAdapter = new StoreAdapter(this, stores);
                    if (currentLocation != null) {
                        storeAdapter.setUserLocation(currentLocation);
                    }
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

        // Handle location-based filtering
        String maxDistanceStr = etMaxDistance.getText().toString().trim();
        if (!maxDistanceStr.isEmpty() && currentLocation != null) {
            try {
                double maxDistance = Double.parseDouble(maxDistanceStr);
                criteria.put("maxDistance", maxDistance);
                criteria.put("userLatitude", currentLocation.getLatitude());
                criteria.put("userLongitude", currentLocation.getLongitude());
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid maximum distance value", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        // Apply filters
        apiClient.filterStores(criteria).thenAccept(filteredStores -> {
            runOnUiThread(() -> {
                if (filteredStores != null) {
                    storeAdapter = new StoreAdapter(this, filteredStores);
                    if (currentLocation != null) {
                        storeAdapter.setUserLocation(currentLocation);
                    }
                    listViewStores.setAdapter(storeAdapter);
                    Toast.makeText(this, "Found " + filteredStores.size() + " stores", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Failed to filter stores", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }
    
    /**
     * Get current location with permission check.
     */
    private void getCurrentLocation() {
        if (!LocationUtils.hasLocationPermission(this)) {
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                LOCATION_PERMISSION_REQUEST_CODE);
            return;
        }
        
        currentLocation = LocationUtils.getLastKnownLocation(this);
        if (currentLocation == null) {
            currentLocation = LocationUtils.getDefaultLocation();
            Toast.makeText(this, "Using default location (Athens, Greece)", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Location updated", Toast.LENGTH_SHORT).show();
        }
        
        // Update adapter with new location if stores are already loaded
        if (storeAdapter != null) {
            storeAdapter.setUserLocation(currentLocation);
        }
    }
    
    /**
     * Clear all filter inputs.
     */
    private void clearAllFilters() {
        etFoodCategory.setText("");
        etMinStars.setText("");
        etMaxStars.setText("");
        etMinVotes.setText("");
        etMaxDistance.setText("");
        spinnerPriceCategory.setSelection(0);
        
        // Reload all stores
        loadAllStores();
        Toast.makeText(this, "Filters cleared", Toast.LENGTH_SHORT).show();
    }
    
    /**
     * Open the map view to show store locations.
     */
    private void showMap() {
        Intent intent = new Intent(this, StoreMapActivity.class);
        startActivity(intent);
    }
    
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                getCurrentLocation();
            } else {
                Toast.makeText(this, "Location permission denied. Using default location.", Toast.LENGTH_SHORT).show();
                currentLocation = LocationUtils.getDefaultLocation();
            }
        }
    }
}

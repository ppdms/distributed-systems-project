package com.fooddelivery.adapters;

import android.content.Context;
import android.location.Location;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.util.Log;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.fooddelivery.R;
import com.fooddelivery.network.ApiClient;
import com.fooddelivery.utils.LocationUtils;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class StoreAdapter extends BaseAdapter {
    private Context context;
    private List<Map<String, Object>> storeList;
    private OnStoreClickListener listener;
    private Location userLocation;

    public interface OnStoreClickListener {
        void onStoreClick(Map<String, Object> store);
    }

    public StoreAdapter(Context context, List<Map<String, Object>> storeList) {
        this.context = context;
        this.storeList = storeList;
        this.userLocation = LocationUtils.getLastKnownLocation(context);
        if (this.userLocation == null) {
            this.userLocation = LocationUtils.getDefaultLocation();
        }
        sortByDistance();
    }
    
    /**
     * Update user location and resort stores by distance.
     */
    public void setUserLocation(Location location) {
        this.userLocation = location;
        sortByDistance();
        notifyDataSetChanged();
    }
    
    /**
     * Sort stores by distance from user location.
     */
    private void sortByDistance() {
        if (userLocation == null) return;
        
        Collections.sort(storeList, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> store1, Map<String, Object> store2) {
                double distance1 = calculateStoreDistance(store1);
                double distance2 = calculateStoreDistance(store2);
                return Double.compare(distance1, distance2);
            }
        });
    }
    
    /**
     * Calculate distance from user to store.
     */
    private double calculateStoreDistance(Map<String, Object> store) {
        if (userLocation == null) return Double.MAX_VALUE;
        
        try {
            double storeLat = ((Number) store.get("latitude")).doubleValue();
            double storeLon = ((Number) store.get("longitude")).doubleValue();
            
            return LocationUtils.calculateDistance(
                userLocation.getLatitude(), userLocation.getLongitude(),
                storeLat, storeLon
            );
        } catch (Exception e) {
            Log.w("StoreAdapter", "Error calculating distance: " + e.getMessage());
            return Double.MAX_VALUE;
        }
    }

    /**
     * Sets the listener for store click events.
     */
    public void setOnStoreClickListener(OnStoreClickListener listener) {
        this.listener = listener;
    }

    @Override
    public int getCount() {
        return storeList.size();
    }

    @Override
    public Object getItem(int position) {
        return storeList.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            convertView = inflater.inflate(R.layout.item_store, parent, false);
        }

        ImageView storeLogo = convertView.findViewById(R.id.iv_store_logo);
        TextView storeName = convertView.findViewById(R.id.tv_store_name);
        TextView storeCategory = convertView.findViewById(R.id.tv_store_category);
        TextView storeRating = convertView.findViewById(R.id.tv_store_rating);

        Map<String, Object> store = storeList.get(position);
        
        // Load store logo via socket protocol
        String storeLogoPath = (String) store.get("storeLogo");
        if (storeLogoPath != null && !storeLogoPath.isEmpty()) {
            // Set default image first
            storeLogo.setImageResource(R.drawable.ic_launcher_background);
            // Load image from server via socket
            ApiClient.getInstance().getImage(storeLogoPath).thenAccept(imageData -> {
                if (imageData != null) {
                    // Convert byte array to bitmap and set it on UI thread
                    Bitmap bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.length);
                    if (bitmap != null) {
                        ((android.app.Activity) context).runOnUiThread(() -> {
                            storeLogo.setImageBitmap(bitmap);
                        });
                    }
                }
            });
        } else {
            storeLogo.setImageResource(R.drawable.ic_launcher_background);
        }
        
        // Display store name with distance and price category
        String storeNameText = (String) store.get("storeName");
        double distance = calculateStoreDistance(store);
        String priceCategory = (String) store.get("priceCategory");
        
        // Add price category if available
        if (priceCategory != null && !"UNKNOWN".equals(priceCategory)) {
            storeNameText += " (" + priceCategory + ")";
        }
        
        // Add distance
        if (distance != Double.MAX_VALUE) {
            storeNameText += " - " + LocationUtils.formatDistance(distance);
        }
        storeName.setText(storeNameText);
        
        storeCategory.setText((String) store.get("foodCategory"));

        Object starsObj = store.get("stars");
        if (starsObj != null) {
            try {
                double stars;
                if (starsObj instanceof Number) {
                    stars = ((Number) starsObj).doubleValue();
                } else if (starsObj instanceof String) {
                    stars = Double.parseDouble((String) starsObj);
                } else {
                    stars = 0.0;
                }

                Object votesObj = store.get("noOfVotes");
                if (votesObj != null && votesObj instanceof Number) {
                    int votes = ((Number) votesObj).intValue();
                    storeRating.setText(String.format("%.1f stars (%d votes)", stars, votes));
                } else {
                    storeRating.setText(String.format("%.1f stars", stars));
                }

            } catch (Exception e) {
                Log.w("StoreAdapter", "Error parsing stars rating: " + e.getMessage());
                storeRating.setText("No rating");
            }
        } else {
            storeRating.setText("No rating");
        }

        convertView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onStoreClick(store);
            }
        });

        return convertView;
    }
}

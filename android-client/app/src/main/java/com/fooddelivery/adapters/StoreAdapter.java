package com.fooddelivery.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import android.util.Log;

import com.fooddelivery.R;
import java.util.List;
import java.util.Map;

public class StoreAdapter extends BaseAdapter {
    private Context context;
    private List<Map<String, Object>> storeList;
    private OnStoreClickListener listener;

    public interface OnStoreClickListener {
        void onStoreClick(Map<String, Object> store);
    }

    public StoreAdapter(Context context, List<Map<String, Object>> storeList) {
        this.context = context;
        this.storeList = storeList;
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

        TextView storeName = convertView.findViewById(R.id.tv_store_name);
        TextView storeCategory = convertView.findViewById(R.id.tv_store_category);
        TextView storeRating = convertView.findViewById(R.id.tv_store_rating);

        Map<String, Object> store = storeList.get(position);
        storeName.setText((String) store.get("storeName"));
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

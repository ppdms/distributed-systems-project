package com.fooddelivery.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import android.widget.Button;
import android.widget.Toast;

import com.fooddelivery.R;
import com.fooddelivery.utils.CartManager;

import java.util.List;
import java.util.Map;

public class ProductAdapter extends BaseAdapter {
    private Context context;
    private List<Map<String, Object>> productList;
    private OnProductClickListener listener;
    private OnCartAddListener cartAddListener;

    public interface OnProductClickListener {
        void onProductClick(Map<String, Object> product);
    }
    
    public interface OnCartAddListener {
        void onCartAdd(String productName, double price);
    }

    public ProductAdapter(Context context, List<Map<String, Object>> productList) {
        this.context = context;
        this.productList = productList;
    }

    /**
     * Sets the listener for product click events.
     */
    public void setOnProductClickListener(OnProductClickListener listener) {
        this.listener = listener;
    }
    
    /**
     * Sets the listener for cart add events.
     */
    public void setOnCartAddListener(OnCartAddListener cartAddListener) {
        this.cartAddListener = cartAddListener;
    }

    @Override
    public int getCount() {
        return productList.size();
    }

    @Override
    public Object getItem(int position) {
        return productList.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            convertView = inflater.inflate(R.layout.item_product, parent, false);
        }

        TextView productName = convertView.findViewById(R.id.product_name);
        TextView productPrice = convertView.findViewById(R.id.product_price);
        TextView productAvailable = convertView.findViewById(R.id.product_available);
        Button btnAddToCart = convertView.findViewById(R.id.btn_add_to_cart);

        Map<String, Object> product = productList.get(position);

        if (productName != null) {
            productName.setText((String) product.get("productName"));
        }

        if (productPrice != null) {
            productPrice.setText(String.format("$%.2f", 
                ((Number) product.get("price")).doubleValue()));
        }

        if (productAvailable != null) {
            productAvailable.setText(String.format("Available: %d", 
                ((Number) product.get("availableAmount")).intValue()));
        }

        // Handle product item click
        convertView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onProductClick(product);
            }
        });

        // Handle add to cart button click
        if (btnAddToCart != null) {
            btnAddToCart.setOnClickListener(v -> {
                String prodName = (String) product.get("productName");
                double price = ((Number) product.get("price")).doubleValue();
                int available = ((Number) product.get("availableAmount")).intValue();

                if (available > 0) {
                    // Use custom listener if set, otherwise use default CartManager
                    if (cartAddListener != null) {
                        cartAddListener.onCartAdd(prodName, price);
                    } else {
                        CartManager.getInstance().addItem(prodName, price, 1);
                        Toast.makeText(context, prodName + " added to cart!", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(context, prodName + " is out of stock!", Toast.LENGTH_SHORT).show();
                }
            });
        }

        return convertView;
    }
}

package models;

import java.util.List;

public class Order {
    private String orderId;
    private String customerId;
    private String storeId;
    private List<OrderItem> items;
    private double totalAmount;
    private String orderStatus;

    public Order(String orderId, String customerId, String storeId, List<OrderItem> items, double totalAmount, String orderStatus) {
        this.orderId = orderId;
        this.customerId = customerId;
        this.storeId = storeId;
        this.items = items;
        this.totalAmount = totalAmount;
        this.orderStatus = orderStatus;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getStoreId() {
        return storeId;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public double getTotalAmount() {
        return totalAmount;
    }

    public String getOrderStatus() {
        return orderStatus;
    }

    public void setOrderStatus(String orderStatus) {
        this.orderStatus = orderStatus;
    }

    public static class OrderItem {
        private String productId;
        private int quantity;
        private double price;

        public OrderItem(String productId, int quantity, double price) {
            this.productId = productId;
            this.quantity = quantity;
            this.price = price;
        }

        public String getProductId() {
            return productId;
        }

        public int getQuantity() {
            return quantity;
        }

        public double getPrice() {
            return price;
        }
    }
}

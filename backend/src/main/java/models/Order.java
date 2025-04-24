package models;

import java.io.Serializable;
import java.util.List;
import enums.OrderStatus;

public class Order implements Serializable {
    private static final long serialVersionUID = 1L;

    private String orderId;
    private String customerId;
    private String storeId;
    private List<OrderItem> items;
    private double totalAmount;
    private OrderStatus orderStatus;

    public Order(String orderId, String customerId, String storeId, List<OrderItem> items, double totalAmount, OrderStatus orderStatus) {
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

    public OrderStatus getOrderStatus() {
        return orderStatus;
    }

    public void setOrderStatus(OrderStatus orderStatus) {
        this.orderStatus = orderStatus;
    }

    public static class OrderItem implements Serializable {
        private static final long serialVersionUID = 1L;

        private String productName;
        private int quantity;
        private double price;

        public OrderItem(String productName, int quantity, double price) {
            this.productName = productName;
            this.quantity = quantity;
            this.price = price;
        }

        public String getProductName() {
            return productName;
        }

        public int getQuantity() {
            return quantity;
        }

        public double getPrice() {
            return price;
        }
    }
}

package enums;

public enum PriceCategory {
    $("Low"),
    $$("Medium"),
    $$$("High");

    private final String category;

    PriceCategory(String category) {
        this.category = category;
    }

    public String getCategory() {
        return category;
    }
}

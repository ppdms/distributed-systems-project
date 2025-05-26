package enums;

public enum ConnectionState {
    CONNECTED("connected"),
    CONNECTING("connecting"),
    DISCONNECTED("disconnected"),
    DISCONNECTING("disconnecting");

    private final String state;

    ConnectionState(String state) {
        this.state = state;
    }

    public String getState() {
        return state;
    }
}

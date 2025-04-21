package protocol;

import java.io.Serializable;

public class Request implements Serializable {
    private String requestType;
    private Object data;

    public Request(String requestType, Object data) {
        this.requestType = requestType;
        this.data = data;
    }

    public String getRequestType() {
        return requestType;
    }

    public void setRequestType(String requestType) {
        this.requestType = requestType;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }
}

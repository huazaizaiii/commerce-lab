package lab.ecommerce.detail.port;

public final class DetailBusy extends RuntimeException {
    public DetailBusy() { super("Detail lookup busy"); }
}

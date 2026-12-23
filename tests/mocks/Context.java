package android.content;
public class Context {
    private final android.content.res.Resources resources = new android.content.res.Resources();
    public android.content.res.Resources getResources() { return resources; }
    public <T> T getSystemService(Class<T> c) { return null; }
    public int checkSelfPermission(String permission) { return -1; }
}

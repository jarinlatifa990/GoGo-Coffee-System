package cafemain;

public class Cafetimer {

    private static final long START_TIME = System.currentTimeMillis();

    /**
     * Returns elapsed seconds since simulation start, formatted to 2 decimal places.
     */
    public static String elapsed() {
        double secs = (System.currentTimeMillis() - START_TIME) / 1000.0;
        return String.format("%.2f", secs);
    }
}
public class FmParams {
    public static void main(String[] a) {
        try {
            Class<?> c = Class.forName("android.media.AudioSystem");
            if (a.length > 0 && a[0].equals("get")) {
                java.lang.reflect.Method g = c.getMethod("getParameters", String.class);
                System.out.println("GET[" + a[1] + "]=" + g.invoke(null, a[1]));
            } else {
                java.lang.reflect.Method s = c.getMethod("setParameters", String.class);
                Object r = s.invoke(null, a[0]);
                System.out.println("SET[" + a[0] + "]=" + r);
                java.lang.reflect.Method g = c.getMethod("getParameters", String.class);
                String k = a.length > 1 ? a[1] : "fm_radio";
                System.out.println("GET[" + k + "]=" + g.invoke(null, k));
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }
}

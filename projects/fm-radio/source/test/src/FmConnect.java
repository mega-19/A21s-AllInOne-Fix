public class FmConnect {
    public static void main(String[] a) {
        try {
            int state = a.length > 0 ? Integer.parseInt(a[0]) : 1; // 1 = available, 0 = unavailable
            int role = a.length > 1 ? Integer.parseInt(a[1]) : 1;  // ROLE_SOURCE=1 (input)
            Class<?> ada = Class.forName("android.media.AudioDeviceAttributes");
            Object attrs = ada.getConstructor(int.class, int.class, String.class)
                    .newInstance(role, 16, ""); // TYPE_FM_TUNER = 16
            Class<?> as = Class.forName("android.media.AudioSystem");
            java.lang.reflect.Method m = as.getMethod("setDeviceConnectionState", ada, int.class, int.class);
            Object r = m.invoke(null, attrs, state, 0);
            System.out.println("setDeviceConnectionState(FM_TUNER, state=" + state + ", role=" + role + ")=" + r);
            java.lang.reflect.Field f = ada.getDeclaredField("mNativeType");
            f.setAccessible(true);
            System.out.println("nativeType=" + f.get(attrs));
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }
}

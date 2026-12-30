package cp;

import java.util.List;
import java.util.Map;

/**
 * Zero-dependency JSON serializer for the shell-side vehicle probe agent.
 */
public final class Json {

    private Json() {
    }

    public static String stringify(Object value) {
        StringBuilder sb = new StringBuilder(256);
        append(sb, value);
        return sb.toString();
    }

    public static void append(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof Boolean) {
            sb.append(((Boolean) value).booleanValue() ? "true" : "false");
            return;
        }
        if (value instanceof Number) {
            if (value instanceof Double) {
                double d = ((Double) value).doubleValue();
                sb.append(Double.isFinite(d) ? Double.toString(d) : "null");
            } else if (value instanceof Float) {
                float f = ((Float) value).floatValue();
                sb.append(Float.isFinite(f) ? Float.toString(f) : "null");
            } else {
                sb.append(value.toString());
            }
            return;
        }
        if (value instanceof String) {
            appendString(sb, (String) value);
            return;
        }
        if (value instanceof Map<?, ?>) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                appendString(sb, String.valueOf(entry.getKey()));
                sb.append(':');
                append(sb, entry.getValue());
            }
            sb.append('}');
            return;
        }
        if (value instanceof List<?>) {
            List<?> list = (List<?>) value;
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                append(sb, list.get(i));
            }
            sb.append(']');
            return;
        }
        if (value instanceof int[]) {
            int[] arr = (int[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        if (value instanceof float[]) {
            float[] arr = (float[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                float f = arr[i];
                sb.append(Float.isFinite(f) ? Float.toString(f) : "null");
            }
            sb.append(']');
            return;
        }
        if (value instanceof double[]) {
            double[] arr = (double[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                double d = arr[i];
                sb.append(Double.isFinite(d) ? Double.toString(d) : "null");
            }
            sb.append(']');
            return;
        }
        if (value instanceof long[]) {
            long[] arr = (long[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        if (value instanceof short[]) {
            short[] arr = (short[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        if (value instanceof byte[]) {
            byte[] arr = (byte[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i] & 0xFF);
            }
            sb.append(']');
            return;
        }
        if (value instanceof boolean[]) {
            boolean[] arr = (boolean[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i] ? "true" : "false");
            }
            sb.append(']');
            return;
        }
        if (value instanceof Object[]) {
            Object[] arr = (Object[]) value;
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                append(sb, arr[i]);
            }
            sb.append(']');
            return;
        }
        appendString(sb, String.valueOf(value));
    }

    private static void appendString(StringBuilder sb, String s) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            String hex = Integer.toHexString(c);
                            sb.append("\\u");
                            for (int j = hex.length(); j < 4; j++) sb.append('0');
                            sb.append(hex);
                        } else {
                            sb.append(c);
                        }
                }
            }
        }
        sb.append('"');
    }
}

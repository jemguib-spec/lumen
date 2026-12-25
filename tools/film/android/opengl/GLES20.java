// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/film.sh : chaque appel OpenGL est écrit sur la sortie, puis rejoué en WebGL par tools/film/rejoue.js.
package android.opengl;
import java.nio.*;
import java.util.*;
public class GLES20 {
    public static final int GL_ARRAY_BUFFER = 34962, GL_BLEND = 3042, GL_CLAMP_TO_EDGE = 33071, GL_COLOR_ATTACHMENT0 = 36064, GL_COLOR_BUFFER_BIT = 16384;
    public static final int GL_COMPILE_STATUS = 35713, GL_DEPTH_ATTACHMENT = 36096, GL_DEPTH_BUFFER_BIT = 256, GL_DEPTH_COMPONENT16 = 33189, GL_DEPTH_TEST = 2929;
    public static final int GL_DYNAMIC_DRAW = 35048, GL_ELEMENT_ARRAY_BUFFER = 34963, GL_EXTENSIONS = 7939, GL_FLOAT = 5126, GL_FRAGMENT_SHADER = 35632, GL_FRAMEBUFFER = 36160;
    public static final int GL_LEQUAL = 515, GL_LESS = 513, GL_LINEAR = 9729, GL_LINEAR_MIPMAP_LINEAR = 9987, GL_LINES = 1;
    public static final int GL_LINK_STATUS = 35714, GL_LUMINANCE = 6409, GL_ONE = 1, GL_ONE_MINUS_SRC_ALPHA = 771, GL_NEAREST = 9728, GL_POINTS = 0;
    public static final int GL_RENDERBUFFER = 36161, GL_REPEAT = 10497, GL_RGB = 6407, GL_RGBA = 6408, GL_SRC_COLOR = 768;
    public static final int GL_STATIC_DRAW = 35044, GL_TEXTURE0 = 33984, GL_TEXTURE_2D = 3553, GL_TEXTURE_MAG_FILTER = 10240, GL_TEXTURE_MIN_FILTER = 10241;
    public static final int GL_TEXTURE_WRAP_S = 10242, GL_TEXTURE_WRAP_T = 10243, GL_TRIANGLES = 4, GL_UNPACK_ALIGNMENT = 3317, GL_UNSIGNED_BYTE = 5121;
    public static final int GL_UNSIGNED_SHORT = 5123, GL_VERTEX_SHADER = 35633, GL_ZERO = 0;
    public static final int GL_VERSION = 7938, GL_DEPTH_COMPONENT = 6402, GL_UNSIGNED_INT = 5125, GL_FRAMEBUFFER_COMPLETE = 36053;
    public static final StringBuilder out = new StringBuilder(1 << 20);
    private static int next = 1;
    private static final Map<Integer, String> src = new HashMap<>();
    private static final Map<Integer, StringBuilder> code = new HashMap<>();
    private static final Map<String, Integer> places = new HashMap<>();
    private static void w(String f, Object... a) {
        out.append("[\"").append(f).append('"');
        for (Object o : a) { out.append(','); if (o instanceof String) quote((String) o); else if (o instanceof float[]) out.append(Arrays.toString((float[]) o)); else out.append(o); }
        out.append("]\n");
    }
    private static void quote(String s) { out.append('"').append(s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")).append('"'); }
    private static String data(Buffer b, int bytes) {
        ByteBuffer o = ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder());
        if (b instanceof FloatBuffer) { FloatBuffer f = ((FloatBuffer) b).duplicate(); f.limit(f.position() + bytes / 4); o.asFloatBuffer().put(f); }
        else if (b instanceof ShortBuffer) { ShortBuffer f = ((ShortBuffer) b).duplicate(); f.limit(f.position() + bytes / 2); o.asShortBuffer().put(f); }
        else { ByteBuffer f = ((ByteBuffer) b).duplicate(); f.limit(f.position() + bytes); o.put(f); }
        return Base64.getEncoder().encodeToString(o.array());
    }
    private static void gen(String what, int n, int[] a, int o) { for (int i = 0; i < n; i++) { a[o + i] = next++; w("gen", what, a[o + i]); } }
    public static int glCreateProgram() { w("gen", "Program", next); code.put(next, new StringBuilder()); return next++; }
    public static int glCreateShader(int t) { w("shader", next, t); return next++; }
    public static void glShaderSource(int s, String x) { src.put(s, x); w("source", s, x); }
    public static void glCompileShader(int s) { w("compile", s); }
    public static void glAttachShader(int p, int s) { code.get(p).append(src.get(s).replaceAll("//[^\n]*", "")); w("attach", p, s); }
    public static void glLinkProgram(int p) { w("link", p); }
    public static void glGetShaderiv(int s, int n, int[] a, int o) { a[o] = 1; }
    public static void glGetProgramiv(int s, int n, int[] a, int o) { a[o] = 1; }
    public static String glGetShaderInfoLog(int s) { return ""; }
    public static String glGetProgramInfoLog(int s) { return ""; }
    public static int glCheckFramebufferStatus(int t) { return GL_FRAMEBUFFER_COMPLETE; }
    public static void glReadPixels(int x, int y, int w, int h, int f, int t, Buffer b) { }
    public static String glGetString(int n) { return n == GL_VERSION ? (Boolean.getBoolean("es2") ? "OpenGL ES 2.0" : "OpenGL ES 3.0") : "GL_EXT_texture_filter_anisotropic"; }
    public static int glGetError() { return 0; }
    private static int place(int p, String n, String kind) {
        String k = p + kind + n;
        Integer v = places.get(k);
        if (v == null) {
            v = code.get(p).toString().split("\\b" + n + "\\b", -1).length < 3 ? -1 : next++; // déclaré et servi
            places.put(k, v);
            if (v >= 0) w(kind, v, p, n);
        }
        return v;
    }
    public static void glClearColor(float r, float g, float b, float a) { w("gl", "clearColor", r, g, b, a); }
    public static int glGetUniformLocation(int p, String n) { return place(p, n, "uniform"); }
    public static int glGetAttribLocation(int p, String n) { return place(p, n, "attrib"); }
    public static void glUseProgram(int p) { w("useProgram", p); }
    public static void glUniform1f(int u, float x) { if (u >= 0) w("u", "uniform1f", u, x); }
    public static void glUniform1i(int u, int x) { if (u >= 0) w("u", "uniform1i", u, x); }
    public static void glUniform2f(int u, float x, float y) { if (u >= 0) w("u", "uniform2f", u, x, y); }
    public static void glUniform3f(int u, float x, float y, float z) { if (u >= 0) w("u", "uniform3f", u, x, y, z); }
    public static void glUniform4f(int u, float x, float y, float z, float t) { if (u >= 0) w("u", "uniform4f", u, x, y, z, t); }
    public static void glUniform4fv(int u, int n, float[] v, int o) { if (u >= 0) w("u", "uniform4fv", u, v); }
    public static void glUniformMatrix4fv(int u, int n, boolean t, float[] v, int o) { if (u >= 0) w("m", u, v); }
    public static void glEnableVertexAttribArray(int a) { w("enable", a); }
    public static void glDisableVertexAttribArray(int a) { w("disable", a); }
    public static void glVertexAttribPointer(int a, int n, int t, boolean norm, int stride, int o) { w("pointer", a, n, t, norm, stride, o); }
    public static void glGenBuffers(int n, int[] a, int o) { gen("Buffer", n, a, o); }
    public static void glGenTextures(int n, int[] a, int o) { gen("Texture", n, a, o); }
    public static void glGenFramebuffers(int n, int[] a, int o) { gen("Framebuffer", n, a, o); }
    public static void glGenRenderbuffers(int n, int[] a, int o) { gen("Renderbuffer", n, a, o); }
    public static void glDeleteTextures(int n, int[] a, int o) { w("delete", "Texture", a[o]); }
    public static void glDeleteFramebuffers(int n, int[] a, int o) { w("delete", "Framebuffer", a[o]); }
    public static void glDeleteRenderbuffers(int n, int[] a, int o) { w("delete", "Renderbuffer", a[o]); }
    public static void glBindBuffer(int t, int b) { w("bind", "Buffer", t, b); }
    public static void glBindTexture(int t, int b) { w("bind", "Texture", t, b); }
    public static void glBindFramebuffer(int t, int b) { w("bind", "Framebuffer", t, b); }
    public static void glBindRenderbuffer(int t, int b) { w("bind", "Renderbuffer", t, b); }
    public static void glBufferData(int t, int n, Buffer b, int u) { w("bufferData", t, data(b, n), u); }
    public static void glTexImage2D(int t, int l, int in, int w, int h, int bd, int f, int type, Buffer b) { w("texImage2D", t, in, w, h, f, type, b == null ? "" : data(b, b.remaining())); }
    public static void glFramebufferTexture2D(int t, int a, int tt, int x, int l) { w("fbTexture", t, a, tt, x); }
    public static void glFramebufferRenderbuffer(int t, int a, int tt, int x) { w("fbRenderbuffer", t, a, tt, x); }
    public static void glPixelStorei(int a0, int a1) { w("gl", "pixelStorei", a0, a1); }
    public static void glGenerateMipmap(int a0) { w("gl", "generateMipmap", a0); }
    public static void glTexParameteri(int a0, int a1, int a2) { w("gl", "texParameteri", a0, a1, a2); }
    public static void glActiveTexture(int a0) { w("gl", "activeTexture", a0); }
    public static void glViewport(int a0, int a1, int a2, int a3) { w("gl", "viewport", a0, a1, a2, a3); }
    public static void glEnable(int a0) { w("gl", "enable", a0); }
    public static void glDisable(int a0) { w("gl", "disable", a0); }
    public static void glDepthFunc(int a0) { w("gl", "depthFunc", a0); }
    public static void glClear(int a0) { w("gl", "clear", a0); }
    public static void glBlendFunc(int a0, int a1) { w("gl", "blendFunc", a0, a1); }
    public static void glDrawArrays(int a0, int a1, int a2) { w("gl", "drawArrays", a0, a1, a2); }
    public static void glDrawElements(int a0, int a1, int a2, int a3) { w("gl", "drawElements", a0, a1, a2, a3); }
    public static void glRenderbufferStorage(int a0, int a1, int a2, int a3) { w("gl", "renderbufferStorage", a0, a1, a2, a3); }
    public static void glDepthMask(boolean b) { w("gl", "depthMask", b); }
}

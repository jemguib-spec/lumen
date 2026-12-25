// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.content.res;
public class AssetManager {
    public java.io.InputStream open(String p) throws java.io.IOException { return new java.io.FileInputStream(System.getProperty("assets") + "/" + p); }
    public String[] list(String p) { String[] l = new java.io.File(System.getProperty("assets") + "/" + p).list(); return l == null ? new String[0] : l; }
}

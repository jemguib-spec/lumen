// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/film.sh : les fichiers convertis par tools/film.sh.
package android.content.res;
public class AssetManager { public java.io.InputStream open(String n) throws java.io.IOException { return new java.io.FileInputStream(System.getProperty("assets") + "/" + n); } }

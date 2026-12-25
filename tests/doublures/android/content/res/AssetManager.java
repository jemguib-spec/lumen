// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure de test (tests/run.sh) : lit assets/ du dépôt.
package android.content.res;
public class AssetManager { public java.io.InputStream open(String n) throws java.io.IOException { return new java.io.FileInputStream("assets/" + n); } }

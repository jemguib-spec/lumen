// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure de test (tests/run.sh).
package android.text;
public class TextUtils {
  public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
  public static String join(CharSequence d, Iterable<?> l) { StringBuilder b = new StringBuilder(); for (Object o : l) { if (b.length() > 0) b.append(d); b.append(o); } return b.toString(); } }

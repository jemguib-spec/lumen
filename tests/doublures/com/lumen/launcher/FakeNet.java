// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure de test (tests/run.sh).
package com.lumen.launcher;
final class FakeNet {
  /** Avance de l'horloge (ms) et Wi-Fi coupé, au choix du test. */
  static volatile long ahead; static volatile boolean down;
  static long now() { return System.currentTimeMillis() + ahead; }
  static java.net.InetAddress localAddress() { if (down) return null; try { return java.net.InetAddress.getByName("127.0.0.1"); } catch (Exception e) { return null; } } }

package eu.kanade.tachiyomi.extension;

/** Compile-only stand-in for the BuildConfig generated in each extension. */
public final class BuildConfig {
  // Not constants, or the compiler would inline them into core
  public static final String EXTENSION_NAME = stub();
  public static final String VERSION_NAME = stub();
  public static final String REPO_NAME = stub();
  public static final String REPO_URL = stub();

  private static String stub() {
    throw new RuntimeException("Stub!");
  }
}

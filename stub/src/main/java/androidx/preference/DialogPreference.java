package androidx.preference;

import android.content.Context;

@SuppressWarnings("unused")
public abstract class DialogPreference extends Preference {

  public DialogPreference(Context context) {
    super(context);
    throw new RuntimeException("Stub!");
  }

  public CharSequence getDialogTitle() {
    throw new RuntimeException("Stub!");
  }

  public void setDialogTitle(CharSequence dialogTitle) {
    throw new RuntimeException("Stub!");
  }

  public CharSequence getDialogMessage() {
    throw new RuntimeException("Stub!");
  }

  public void setDialogMessage(CharSequence dialogMessage) {
    throw new RuntimeException("Stub!");
  }
}

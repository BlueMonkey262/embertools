package x.y.z;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Pick which app the Home button opens. Lists every installed app that
 * registered a Home screen. Picking one makes it the target and opens it.
 * The stock Amazon launcher is offered too, behind a password (Lock).
 *
 * Also reachable without the UI: the notification's switch action, and over
 * ADB with
 *   am start -n <helper>/<helper>.PickerActivity --es pick <pkg>/<activity>
 */
public class PickerActivity extends Activity {
    static final String EXTRA_PICK = "pick";

    /** A list row: an app's Home screen, the stock launcher, or the password row. */
    private static final int ROW_APP = 0, ROW_FIRE = 1, ROW_PASSWORD = 2;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String pick = getIntent().getStringExtra(EXTRA_PICK);
        if (pick != null) {
            // The no-UI path (notification action, ADB) never reaches the stock
            // launcher: that one is only offered behind the password below.
            ComponentName cn = ComponentName.unflattenFromString(pick);
            if (cn != null && !Targets.isStock(cn) && Targets.installed(this, cn)) choose(this, cn);
            finish();
            return;
        }
        setTitle(R.string.picker_title);

        final List<ResolveInfo> apps = Targets.homeApps(this);
        final ComponentName cur = Targets.current(this);
        final PackageManager pm = getPackageManager();
        final boolean fireInstalled = Targets.installed(this, Targets.FIRE);
        final int extra = fireInstalled ? 2 : 1;

        ListView list = new ListView(this);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return apps.size() + extra; }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            int kind(int i) {
                if (i < apps.size()) return ROW_APP;
                return (fireInstalled && i == apps.size()) ? ROW_FIRE : ROW_PASSWORD;
            }
            public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout row = new LinearLayout(PickerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = dp(16);
                row.setPadding(pad, dp(12), pad, dp(12));

                Drawable d = null;
                String text;
                switch (kind(i)) {
                    case ROW_APP: {
                        ResolveInfo ri = apps.get(i);
                        d = ri.loadIcon(pm);
                        String label = ri.loadLabel(pm).toString();
                        text = component(ri).equals(cur) ? getString(R.string.picker_current, label) : label;
                        break;
                    }
                    case ROW_FIRE: {
                        try { d = pm.getActivityIcon(Targets.FIRE); } catch (Exception ignored) { }
                        String label = getString(R.string.fire_row);
                        text = Targets.isStock(cur) ? getString(R.string.picker_current, label) : label;
                        break;
                    }
                    default:
                        text = getString(Lock.isSet(PickerActivity.this)
                                ? R.string.change_password : R.string.set_password);
                }
                ImageView icon = new ImageView(PickerActivity.this);
                icon.setImageDrawable(d);
                row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

                TextView tv = new TextView(PickerActivity.this);
                tv.setText(text);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                tv.setPadding(pad, 0, 0, 0);
                row.addView(tv);
                return row;
            }
        });
        // No lambdas: the helper is compiled against android.jar alone, which
        // has no LambdaMetafactory.
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int i, long id) {
                if (i < apps.size()) {
                    choose(PickerActivity.this, component(apps.get(i)));
                    finish();
                } else if (fireInstalled && i == apps.size()) {
                    pickFire();
                } else {
                    changePassword();
                }
            }
        });
        setContentView(list);
    }

    /** The stock launcher: ask for the password (or have one set first). */
    private void pickFire() {
        if (!Lock.isSet(this)) {
            toast(getString(R.string.need_password_first));
            changePassword();
            return;
        }
        askPassword(getString(R.string.enter_password), new Answer() {
            public void got(String pw) {
                if (checkOrComplain(pw)) {
                    choose(PickerActivity.this, Targets.FIRE);
                    finish();
                }
            }
        });
    }

    /** Set the password, or change it after the current one is given. */
    private void changePassword() {
        if (!Lock.isSet(this)) {
            askNewPassword();
            return;
        }
        askPassword(getString(R.string.current_password), new Answer() {
            public void got(String pw) {
                if (checkOrComplain(pw)) askNewPassword();
            }
        });
    }

    private void askNewPassword() {
        askPassword(getString(R.string.new_password, Lock.MIN_LENGTH), new Answer() {
            public void got(final String first) {
                if (first.length() < Lock.MIN_LENGTH) {
                    toast(getString(R.string.too_short, Lock.MIN_LENGTH));
                    return;
                }
                askPassword(getString(R.string.repeat_password), new Answer() {
                    public void got(String second) {
                        if (!first.equals(second)) {
                            toast(getString(R.string.mismatch));
                            return;
                        }
                        Lock.set(PickerActivity.this, first);
                        toast(getString(R.string.password_saved));
                        recreate();
                    }
                });
            }
        });
    }

    private boolean checkOrComplain(String pw) {
        long wait = Lock.lockedSeconds();
        if (wait > 0) {
            toast(getString(R.string.locked_out, (int) wait));
            return false;
        }
        if (Lock.check(this, pw)) return true;
        wait = Lock.lockedSeconds();
        toast(wait > 0 ? getString(R.string.locked_out, (int) wait) : getString(R.string.wrong_password));
        return false;
    }

    private interface Answer { void got(String text); }

    private void askPassword(String title, final Answer answer) {
        final EditText input = new EditText(this);
        // setSingleLine before the password type: it resets the transformation,
        // which would show the password in clear text.
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTransformationMethod(PasswordTransformationMethod.getInstance());
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dlg, int which) {
                        answer.got(input.getText().toString());
                    }
                })
                .show();
        input.requestFocus();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    static ComponentName component(ResolveInfo ri) {
        return new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
    }

    /** Make `cn` the Home target, refresh the redirect service and open it. */
    static void choose(Context c, ComponentName cn) {
        Targets.set(c, cn);
        RedirectService.targetChanged();
        StatusNotification.show(c);
        Targets.launch(c, cn);
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }
}

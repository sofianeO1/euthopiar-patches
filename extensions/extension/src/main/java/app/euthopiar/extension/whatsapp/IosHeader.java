package app.euthopiar.extension.whatsapp;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Barra in alto della schermata Chat di WhatsApp in stile iPhone.
 *
 * - Il titolo grande ("Chats") scende su una riga tutta sua, sotto i pulsanti.
 * - Il pulsante "Nuova chat" (il tasto in basso a destra) diventa un'icona "+" nella barra in alto.
 *
 * Tutto viene fatto dopo che WhatsApp ha creato le sue viste, così il codice di WhatsApp
 * continua a funzionare come prima (per esempio nasconde il titolo nelle altre schede).
 */
@SuppressWarnings("unused")
public final class IosHeader {

    private static final String TAG = "WhatsAppSF";

    /** Altezza della riga del titolo, in dp. Usata anche per spostare giù la lista delle chat. */
    public static final int TITLE_ROW_DP = 52;

    private static final String NEW_CHAT_ICON = "sf_ic_plus_circle";
    private static final String TITLE_TEXT = "sf_title_text";

    private static WeakReference<MenuItem> newChatItem = new WeakReference<>(null);

    private IosHeader() {
    }

    private static int dp(float value) {
        return Math.round(value * Resources.getSystem().getDisplayMetrics().density);
    }

    private static int id(Activity activity, String name, String type) {
        return activity.getResources().getIdentifier(name, type, activity.getPackageName());
    }

    /**
     * Chiamato da ConversationsFragment: spazio in alto della lista delle chat.
     * Aggiunge l'altezza della riga del titolo, che ora sta sotto i pulsanti.
     */
    public static int listTop(int original) {
        return original + dp(TITLE_ROW_DP);
    }

    /** Chiamato alla fine di HomeActivity.onCreate. */
    public static void onHomeCreated(final Activity activity) {
        try {
            final Ids ids = new Ids(activity);
            final View decor = activity.getWindow().getDecorView();
            decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    try {
                        update(activity, ids);
                    } catch (Throwable t) {
                        Log.e(TAG, "Aggiornamento barra in alto non riuscito", t);
                    }
                    return true;
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "Barra in alto in stile iPhone non attivata", t);
        }
    }

    /** Chiamato alla fine di HomeActivity.onCreateOptionsMenu: aggiunge il "+" accanto alla fotocamera. */
    public static void onCreateOptionsMenu(final Activity activity, Menu menu) {
        try {
            if (menu == null) return;
            int iconId = id(activity, NEW_CHAT_ICON, "drawable");
            if (iconId == 0) return;

            MenuItem item = menu.add(Menu.NONE, View.generateViewId(), 0, "Nuova chat");
            Drawable icon = activity.getDrawable(iconId);
            if (icon != null) {
                icon = icon.mutate();
                TextView title = titleView(activity, new Ids(activity));
                if (title != null) icon.setTint(title.getCurrentTextColor());
            }
            item.setIcon(icon);
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            item.setVisible(isChatsTab(activity, new Ids(activity)));
            item.setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                @Override
                public boolean onMenuItemClick(MenuItem menuItem) {
                    openNewChat(activity);
                    return true;
                }
            });
            newChatItem = new WeakReference<>(item);
            plusColor = 0;
        } catch (Throwable t) {
            Log.e(TAG, "Pulsante + non aggiunto", t);
        }
    }

    private static void openNewChat(Activity activity) {
        Ids ids = new Ids(activity);
        View fab = ids.fab == 0 ? null : activity.findViewById(ids.fab);
        if (fab == null && ids.extendedFab != 0) fab = activity.findViewById(ids.extendedFab);
        if (fab != null) fab.performClick();
    }

    private static final class Ids {
        final int title;
        final int header;
        final int toolbarContainer;
        final int fab;
        final int extendedFab;
        final int titleText;

        Ids(Activity activity) {
            title = id(activity, "toolbar_logo_text", "id");
            header = id(activity, "header", "id");
            toolbarContainer = id(activity, "toolbar_container", "id");
            fab = id(activity, "fab", "id");
            extendedFab = id(activity, "extended_fab", "id");
            titleText = id(activity, TITLE_TEXT, "string");
        }
    }

    private static TextView titleView(Activity activity, Ids ids) {
        if (ids.title == 0) return null;
        View view = activity.findViewById(ids.title);
        return view instanceof TextView ? (TextView) view : null;
    }

    private static boolean isChatsTab(Activity activity, Ids ids) {
        TextView title = titleView(activity, ids);
        return title != null && title.getVisibility() == View.VISIBLE && title.isAttachedToWindow();
    }

    private static boolean fabHidden;
    private static int plusColor;
    private static ViewOutlineProvider fabOutline;

    private static void update(Activity activity, Ids ids) {
        TextView title = titleView(activity, ids);
        View header = ids.header == 0 ? null : activity.findViewById(ids.header);
        View container = ids.toolbarContainer == 0 ? null : activity.findViewById(ids.toolbarContainer);

        if (title != null && header instanceof LinearLayout && container != null) {
            moveTitleBelowButtons(activity, ids, title, (LinearLayout) header, container);
        }

        boolean chats = isChatsTab(activity, ids);

        MenuItem item = newChatItem.get();
        if (item != null && item.isVisible() != chats) item.setVisible(chats);

        // Il "+" prende lo stesso colore del titolo (e delle altre icone), anche se cambia tema.
        if (item != null && title != null) {
            int color = title.getCurrentTextColor();
            if (color != plusColor && item.getIcon() != null) {
                Drawable icon = item.getIcon().mutate();
                icon.setTint(color);
                item.setIcon(icon);
                plusColor = color;
            }
        }

        // Nella schermata Chat il tasto in basso a destra sparisce: ora c'è il "+" in alto.
        View fab = ids.fab == 0 ? null : activity.findViewById(ids.fab);
        if (fab != null) {
            if (chats && item != null) {
                if (!fabHidden || fab.isClickable()) {
                    fab.setClipBounds(new Rect());
                    // Senza contorno non resta nemmeno l'ombra.
                    if (fab.getOutlineProvider() != null) fabOutline = fab.getOutlineProvider();
                    fab.setOutlineProvider(null);
                    fab.setClickable(false);
                    fab.setLongClickable(false);
                    fab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                    fabHidden = true;
                }
            } else if (fabHidden) {
                fab.setClipBounds(null);
                fab.setOutlineProvider(fabOutline != null ? fabOutline : ViewOutlineProvider.BACKGROUND);
                fab.setClickable(true);
                fab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                fabHidden = false;
            }
        }
    }

    private static void moveTitleBelowButtons(Activity activity, Ids ids, TextView title,
                                              LinearLayout header, View container) {
        if (title.getParent() != header) {
            ViewGroup parent = (ViewGroup) title.getParent();
            if (parent != null) parent.removeView(title);

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TITLE_ROW_DP));
            header.addView(title, header.indexOfChild(container) + 1, params);

            title.setGravity(Gravity.BOTTOM | Gravity.START);
            title.setPaddingRelative(dp(16), 0, dp(16), dp(4));
            title.setSingleLine(true);

            if (ids.titleText != 0) {
                CharSequence text = activity.getText(ids.titleText);
                if (text.length() > 0) title.setText(text);
            }
        }

        // Stesso colore di sfondo della barra, così la lista scorre sotto il titolo senza vedersi.
        Drawable background = container.getBackground();
        if (background instanceof ColorDrawable) {
            int color = ((ColorDrawable) background).getColor();
            Drawable current = title.getBackground();
            if (!(current instanceof ColorDrawable) || ((ColorDrawable) current).getColor() != color) {
                title.setBackgroundColor(color);
            }
        } else if (background != null && title.getBackground() == null) {
            Drawable.ConstantState state = background.getConstantState();
            if (state != null) title.setBackground(state.newDrawable().mutate());
        }
    }
}

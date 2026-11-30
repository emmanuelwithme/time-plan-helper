package tw.dayplan.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (CountdownNotifications.REFRESH.equals(action)) {
            CountdownNotifications.refresh(context);
        } else if (Reminders.FIRE.equals(action)) {
            if (!ReminderService.start(context, false)) Reminders.deliver(context, null);
        } else if (Reminders.STOP_COUNTDOWN.equals(action)) {
            long id = intent.getLongExtra(Reminders.ID, -1);
            Reminders.stopCountdown(context, id);
            CurrentTaskNotifications.stop(context, id, intent.getLongExtra(Reminders.REVISION, -1));
        } else if (CurrentTaskNotifications.STOP.equals(action)) {
            CurrentTaskNotifications.stop(context, intent.getLongExtra(Reminders.ID, -1),
                    intent.getLongExtra(Reminders.REVISION, -1));
        } else {
            if (Intent.ACTION_TIMEZONE_CHANGED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)) {
                PlanStore.get(context).rebaseFirstReminders();
                Reminders.refreshScreens(context);
            }
            CountdownNotifications.refresh(context);
            Reminders.schedule(context);
        }
    }
}

package tw.dayplan.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Reminders.FIRE.equals(action)) {
            if (!ReminderService.start(context, false)) Reminders.deliver(context, null);
        } else if (Reminders.STOP_COUNTDOWN.equals(action)) {
            long id = intent.getLongExtra(Reminders.ID, -1);
            Reminders.stopCountdown(context, id);
            CurrentTaskNotifications.stop(context, id, intent.getLongExtra(Reminders.REVISION, -1));
        } else if (CurrentTaskNotifications.STOP.equals(action)) {
            CurrentTaskNotifications.stop(context, intent.getLongExtra(Reminders.ID, -1),
                    intent.getLongExtra(Reminders.REVISION, -1));
        } else if (Reminders.DISMISS.equals(action)) {
            Reminders.closeAttempt(context, intent.getLongExtra(Reminders.ID, -1),
                    intent.getLongExtra(Reminders.REVISION, -1), intent.getIntExtra(Reminders.ATTEMPT, -1));
        } else {
            if (Intent.ACTION_TIMEZONE_CHANGED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)) {
                PlanStore.get(context).rebaseFirstReminders();
                Reminders.refreshScreens(context);
            }
            Reminders.schedule(context);
        }
    }
}

# Aura 0.8.7

One new option for the persistent reminder, asked for by a user.

## Unlock counts as seen

- Settings → Persistent reminder → "Unlock counts as seen", off by default.
- While the reminder is on, unlocking the phone stops the reminder and marks the notifications already in the shade as seen. The ring stays dark until a new notification arrives.
- The unlock is caught as soon as the phone is unlocked, so a quick look shorter than the reminder interval still counts.
- A locked screen never counts as seen, and quiet hours keep their behaviour.
- With the option off, nothing changes: the reminder keeps flashing after an unlock until the notification is dismissed.

## Compatibility

- Same signing key as 0.8.6, no new permission, nothing to reconfigure. Rules, colours and settings are kept.

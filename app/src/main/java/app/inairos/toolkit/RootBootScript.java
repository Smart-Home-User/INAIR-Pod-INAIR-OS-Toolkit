package app.inairos.toolkit;

/** Fixed-purpose code, no configurable shell fragments or embedded credentials. */
final class RootBootScript {
    static final String NAME = "inair-toolkit-boot.sh";
    static final String MARKER = "# INAIR_TOOLKIT_ROOT_BOOT_HELPER_V1\n";

    private RootBootScript() {}

    static String content() {
        return "#!/system/bin/sh\n" + MARKER + """
                # Optional, bounded late-start handoff. Only this owned script can be removed.
                helper=/data/adb/service.d/inair-toolkit-boot.sh
                gate=/data/user_de/0/app.inairos.toolkit/shared_prefs/root_boot_helper.xml
                armed() {
                  [ -f "$gate" ] && [ ! -L "$gate" ] &&
                    /system/bin/grep -q '<boolean name="armed" value="true"' "$gate"
                }
                missing_gate() {
                  [ ! -e "$gate" ] && [ ! -L "$gate" ]
                }
                owned_identity() {
                  [ "$0" = "$helper" ] && [ -f "$helper" ] && [ ! -L "$helper" ] || return 1
                  for directory in /data/adb /data/adb/service.d; do
                    [ -d "$directory" ] && [ ! -L "$directory" ] || return 1
                    directory_stat=$(/system/bin/stat -c '%u:%a' "$directory" 2>/dev/null) || return 1
                    directory_uid=${directory_stat%%:*}
                    directory_mode=${directory_stat#*:}
                    [ "$directory_uid" = 0 ] || return 1
                    # Android mksh and Magisk ash differ on octal arithmetic; compare mode digits.
                    case "$directory_mode" in [0-7][0145][0145]) ;; *) return 1;; esac
                  done
                  [ "$(/system/bin/head -n 2 "$helper" 2>/dev/null)" = '#!/system/bin/sh
                # INAIR_TOOLKIT_ROOT_BOOT_HELPER_V1' ] || return 1
                  identity=$(/system/bin/stat -c '%u:%g:%a:%d:%i:%s:%Y' "$helper" 2>/dev/null) || return 1
                  case "$identity" in 0:0:700:*) printf '%s\\n' "$identity";; *) return 1;; esac
                }
                absent_from_package_manager() {
                  # Include disabled apps, retained package data and every Android user.
                  packages=$(/system/bin/timeout 5 /system/bin/cmd package list packages -u --user all 2>/dev/null) || return 1
                  printf '%s\\n' "$packages" | /system/bin/grep -qx 'package:android' || return 1
                  printf '%s\\n' "$packages" | /system/bin/grep -Eqv '^package:[A-Za-z0-9_][A-Za-z0-9_.]*$' && return 1
                  printf '%s\\n' "$packages" | /system/bin/grep -qx 'package:app.inairos.toolkit' && return 1
                  return 0
                }
                cleanup_after_uninstall() {
                  missing_gate && [ "$(/system/bin/id -u)" = 0 ] || return 0
                  original_identity=$(owned_identity) || return 0
                  while missing_gate; do
                    read uptime_value unused < /proc/uptime
                    [ "${uptime_value%%.*}" -lt "$deadline" ] || return 0
                    if [ "$(/system/bin/getprop sys.boot_completed)" = 1 ] &&
                       [ "$(/system/bin/timeout 3 /system/bin/am get-started-user-state 0 2>/dev/null)" = RUNNING_UNLOCKED ]; then
                      # An absent prefs file alone never proves uninstall. Errors keep the file inert.
                      absent_from_package_manager || return 0
                      /system/bin/sleep 5 || return 0
                      read uptime_value unused < /proc/uptime
                      [ "${uptime_value%%.*}" -lt "$deadline" ] || return 0
                      missing_gate && absent_from_package_manager && missing_gate || return 0
                      current_identity=$(owned_identity) || return 0
                      [ "$current_identity" = "$original_identity" ] || return 0
                      # Fixed target only; never remove a replacement, foreign file or app data.
                      /system/bin/rm -f /data/adb/service.d/inair-toolkit-boot.sh &&
                        /system/bin/log -p i -t INAIRRecovery 'root_boot_helper_removed_after_uninstall'
                      return 0
                    fi
                    /system/bin/sleep 2 || return 0
                  done
                }
                read uptime_value unused < /proc/uptime
                deadline=$(( ${uptime_value%%.*} + 180 ))
                fast_deadline=$(( ${uptime_value%%.*} + 30 ))
                if ! armed; then
                  cleanup_after_uninstall
                  exit 0
                fi
                while armed; do
                  read uptime_value unused < /proc/uptime
                  [ "${uptime_value%%.*}" -lt "$deadline" ] || exit 0
                  if [ "$(/system/bin/getprop sys.boot_completed)" = 1 ] &&
                     [ "$(/system/bin/timeout 3 /system/bin/am get-started-user-state 0 2>/dev/null)" = RUNNING_UNLOCKED ]; then
                    # Dispatch exactly once. The activity rechecks current settings/boot/Stop.
                    /system/bin/log -p i -t INAIRRecovery "root_boot_helper_dispatch: uptime_seconds=${uptime_value%%.*}"
                    /system/bin/timeout 8 /system/bin/am start --user 0 --display 0 -f """
                + " " + NativeRecoveryLaunch.FLAGS + " -n " + NativeRecoveryLaunch.BOOT_COMPONENT
                + " >/dev/null 2>&1\n" + """
                    exit 0
                  fi
                  read uptime_value unused < /proc/uptime
                  if [ "${uptime_value%%.*}" -lt "$fast_deadline" ]; then
                    /system/bin/sleep 0.5 || /system/bin/sleep 1
                  else
                    /system/bin/sleep 2
                  fi
                done
                """;
    }
}

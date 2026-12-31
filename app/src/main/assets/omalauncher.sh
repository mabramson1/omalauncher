#!/bin/bash
# omalauncher: the phone's location, calendar, AirPods, battery, sensors and steps as JSON,
# notifications and Android's share sheet, the phone folders the user let
# Linux reach, the screen, and what widgets read and do on Android, for agents and scripts (see PhoneBridge.kt). Only what the
# launcher was already allowed; acting as the user in other apps waits for their allow. Drops a request into the launcher's inbox and waits.
# /usr/local/bin/phone, its name until 0.20, runs this too.
set -u
inbox=${OMALAUNCHER_INBOX:-/run/user/0/phone}

usage() {
  local out=2 code=2
  [ "${1-}" = help ] && out=1 code=0
  cat >&$out <<USAGE
usage: omalauncher location       {lat, lon, accuracy (metres), time}, approximate
       omalauncher calendar [days]
                                  the events still to come from today on, 14 days
                                  unless given (at most 366): [{id, eventId,
                                  title, start, end, allDay, calendar, color,
                                  location}]
       omalauncher airpods        the connected AirPods: batteries, mode, settings
       omalauncher airpods <control> [value]
                                  off, anc, transparency, adaptive, next;
                                  conversation, oneBud, earDetection [on|off];
                                  adaptiveLevel <0-100>
       omalauncher battery        {level, charging, status, plugged, saver,
                                  temp, voltage, health, technology, cycles}
       omalauncher sms [limit]    the newest texts: [{id, thread, address, name,
                                  text, time, outgoing, failed, read}]; 20 unless
                                  given, up to 200
       omalauncher sms send <number> <text...>
                                  sends a text once the user allows it on the
                                  phone: {sent: true}, or {opened: true} when
                                  only the messaging app could take it and stays
                                  open for the user to send it
       omalauncher calls [limit]  past calls, newest first: [{id, app, direction
                                  (in|out|missed), name, number, start, duration,
                                  contact}]; 20 unless given, up to 200
       omalauncher environment    {pressure (hPa), altitude (m, from the
                                  pressure), light (lux), temp (°C), humidity
                                  (%)}, null where the phone has no such sensor
       omalauncher steps          {today, since}: the steps walked today, counted
                                  from since, in Unix seconds (midnight, or when
                                  the launcher started counting that day)
       omalauncher notify [--app <file>] <title> [text]
                                  a notification on the phone (tapped, it opens
                                  the home screen, or that owl app); prints nothing
       omalauncher share <file>...
                                  Android's share sheet for the files, for the
                                  user to pick an app; prints nothing
       omalauncher folders        the phone folders you can reach: [{name}]; the
                                  user adds them in the launcher's settings
                                  (permissions)
       omalauncher ls [folder[/path]]
                                  what's in one: [{name, dir, size, modified}]
       omalauncher get <folder/path>... <dest>
                                  copies phone files or folders into Linux, as
                                  cp -r does; prints the paths written
       omalauncher put <file>... <folder[/path]>
                                  copies Linux files or folders into a phone
                                  folder, as cp -r does, leaving out links inside
                                  a folder; prints the paths written
       omalauncher pick [dir]     Android's file picker, for the user to choose
                                  files from anywhere on the phone (Download
                                  too); copies them into dir (~/Downloads) and
                                  prints their paths
       omalauncher devices        the connected devices (other phones, Omarchy
                                  computers), both ways: [{id, name, follows,
                                  theme, background, widgets}]; follows is "this
                                  phone" or "it". widgets: the synced ones
       omalauncher devices sync <device> theme|background on|off
       omalauncher devices sync <device> widget <name> on|off
                                  what syncs with one (by name or id); prints
                                  the list again
       omalauncher devices disconnect <device>
       omalauncher devices connect
                                  shows a code on the phone's screen for the
                                  user to scan with the other device, which asks
                                  them; the user confirms there, not you
       omalauncher screen         what's on the screen now: {app, label, width,
                                  height, keyboard, nodes: [{id, role, text,
                                  desc, label, state, res, bounds: [left, top,
                                  right, bottom], click, edit, scroll, checked,
                                  selected, focused, disabled, range: [min, max,
                                  now]}]}, a line per node; label is what a
                                  field is called, text what's in it; cut: true
                                  when there was more than it lists
       omalauncher screen shot [file]
                                  a JPEG of the screen (in /tmp unless given;
                                  a file ending in .png is a PNG):
                                  {path, width, height}
       omalauncher screen open <app|link>
                                  starts an Android or Linux app by its name,
                                  package or id, or opens a link (https:, tel:, geo:, mailto:...)
       omalauncher screen tap <id> | <x> <y> | <text> | text <text>
                                  taps a node of the last \`omalauncher screen\`,
                                  a point in pixels or as percentages of the
                                  screen (tap 50% 85%: the same in any picture),
                                  or the node with that text; a number alone is
                                  an id, so a button that says 7 is: tap text 7
       omalauncher screen hold <id> | <x> <y> | <text> | text <text>
                                  the same, held down (a long press)
       omalauncher screen scroll up|down|left|right [id]
                                  scrolls the list a node is in, or the
                                  screen's biggest (down shows what's below)
       omalauncher screen scroll to <text>
                                  until a node says it, down to the list's end
                                  and then up: prints that node
       omalauncher screen swipe <x1> <y1> <x2> <y2> [ms]
                                  a finger from one point to the other, points
                                  in pixels or percentages (300 ms unless given)
       omalauncher screen drag <x1> <y1> <x2> <y2> [hold]
                                  takes what's at the first point to the second
                                  and stops there before it lifts; hold presses
                                  until it comes loose first, as an app icon needs
       omalauncher screen zoom in|out [<x> <y>]
                                  two fingers around a point, or the middle of
                                  the screen
       omalauncher screen set <id> | <text> <value>
                                  moves a slider (a node with a range)
       omalauncher screen type [<id> | <label>] <text>
                                  types at the cursor of the field with the
                                  focus, or the one named, like the keyboard
       omalauncher screen fill [<id> | <label>] <text>
                                  replaces that field's whole text
       omalauncher screen key <key>
                                  enter, tab, backspace, delete, escape, space,
                                  up, down, left, right, home, end, pageup,
                                  pagedown, selectall, copy, cut or paste in
                                  that field (enter needs Android 11, the
                                  others 13)
       omalauncher screen wait <text> [seconds]
                                  until a node with that text shows (10 s
                                  unless given, at most 90): prints that node
       omalauncher screen back | home | recents
                                  Android's back, home and recent apps
       omalauncher screen do '<step>' '<step>'...
                                  several commands in one go, each in quotes
                                  without the word screen ('tap Search'
                                  'type "pizza near me"' 'key enter'); stops at
                                  the first that doesn't work, and prints the
                                  screen after the last, like omalauncher screen;
                                  a game lists nothing, so there it saves a
                                  picture instead, as does a last step 'shot'
       omalauncher screen save <name>
                                  keeps what was done on the screen since the
                                  last \`omalauncher screen open\` as a task that
                                  runs again without an agent; save one when the
                                  user asks you to remember how
       omalauncher screen run <name>
                                  runs a saved task, waiting for each button;
                                  says at which step it stopped if the app changed
       omalauncher screen tasks | forget <name>
                                  the saved tasks; forgets one
       omalauncher screen note <text> | notes | unnote <n>
                                  keeps a note for the app in front (where its
                                  buttons are, what gets past its intro); its
                                  listings and pictures carry its notes from
                                  then on, so keep what you learn; notes lists
                                  them, unnote forgets one by its number
       omalauncher screen undo
                                  reverses the last thing done on the screen
                                  (back, or clears what was typed)
       omalauncher screen notifications | quick
                                  pulls down the notifications or the quick
                                  settings; back closes them
                                  acting in an app (tap, hold, scroll, swipe,
                                  drag, zoom, set, type, fill, key) asks the user once for each
                                  app; all of screen needs the launcher from
                                  GitHub or F-Droid, with "screen lock and
                                  agents" on in its settings (permissions).
                                  Each prints nothing once the screen has
                                  settled
       omalauncher game balatro <cards>... [joker=<name>]... [level=<hand>:<n>]...
                       [need=<score>] [discards=<n>]
                                  scores every play of a Balatro hand (AS 10H
                                  KD QC.glass 7S.red stone; jokers by name in
                                  order, or as an effect: joker=+4mult
                                  joker=x1.5 joker=+30chips) and prints the best
                                  with its chips, mult and score; with discards
                                  left and need not reached, which cards to
                                  throw and the chance of reaching it
       omalauncher-sync call <request>...
                                  a request to a device this phone follows, as
                                  JSON (omalauncher-sync --help lists them)
       omalauncher appwidgets
                                  the Android apps' widgets on this phone:
                                  [{provider, label, w, h, work}]
       omalauncher appwidgets placed
                                  the ones on home: [{id, provider, page}]
       omalauncher appwidgets add <provider> [page]
                                  puts one on home (the page showing unless
                                  given): {id, page}; move it in layout.toml.
                                  Android asks the user the first time, in the
                                  launcher's own menu, not here
       omalauncher appwidgets remove <id>
       omalauncher android <source>
                                  what a widget reads from Android, as JSON:
                                  notifications, calendar, calls, sms, media,
                                  battery, power, device, system, network,
                                  volume, alarm, modes, sim, airpods, location,
                                  motion, apps, agents, recent, drawer
       omalauncher mcp            the phone as an MCP server on stdin and stdout,
                                  for an agent's MCP settings: its notifications,
                                  calendar, texts and widget actions as tools
       omalauncher do <action> [argument]...
                                  what a widget does, as its handler is written
                                  (media play, notification reply <key> <text>,
                                  sms send <number> <text>, open <package>,
                                  dnd on, torch on...); texts, notification
                                  replies and buttons, clearing them all and
                                  calls wait for the user to allow them on the
                                  phone; prints nothing
       omalauncher version        {version, versionCode, commands}

Words that start with - are kept for options; put -- before one meant as
a title, text or file (omalauncher notify -- "-5 degrees out").
/sdcard holds only files Linux put there itself (any in Download and
Documents, pictures in Pictures); the rest of the phone's files are reached
through the folders.
With "all files" on in the launcher's settings (permissions; only in the
launcher from GitHub or F-Droid), /sdcard holds all of them.
Times are Unix seconds. Prints JSON and exits 0, or says why not on stderr:
  1  nothing to say (no fix yet, no AirPods connected, no such file...)
  2  wrong arguments
  3  the launcher isn't allowed it: a widget showing it asks, or Android's
     settings for the app (notifications: the launcher's settings, permissions;
     a phone folder: the launcher's settings, permissions); or the user said no
  4  the launcher isn't running or didn't answer

Other commands of the launcher's: owl-check and owl-send (home-screen widgets),
omarchy-edit <file> (its editor), omarchy-files [folder] (its file manager),
omaterminal (a terminal window), omarchy-voice (the voice screen) and xdg-open
<link> (Android's browser). ~/.config/omalauncher/AGENTS.md explains it all.
USAGE
  exit $code
}

# The launcher doesn't know where this runs: Linux paths go to it as absolute ones.
absolute() {
  case $1 in
    /*) printf '%s' "$1" ;;
    *) printf '%s' "$PWD/$1" ;;
  esac
}

[ $# -ge 1 ] || usage
case $1 in
  -h | --help | help) usage help ;;
  --version) set -- version ;;
esac
cmd=$1
shift
words=()
notify_app=
while [ $# -gt 0 ]; do
  case $1 in
    --)
      shift
      words+=("$@")
      break
      ;;
    -h | --help) usage help ;;
    --app)
      if [ "$cmd" != notify ]; then
        echo "omalauncher: $cmd has no option $1 (put -- before a word that starts with -)" >&2
        exit 2
      fi
      if [ $# -lt 2 ] || [ -z "$2" ]; then
        echo "omalauncher: notify: --app needs a file name" >&2
        exit 2
      fi
      notify_app=$2
      shift
      ;;
    --app=*)
      if [ "$cmd" != notify ]; then
        echo "omalauncher: $cmd has no option $1 (put -- before a word that starts with -)" >&2
        exit 2
      fi
      notify_app=${1#*=}
      if [ -z "$notify_app" ]; then
        echo "omalauncher: notify: --app needs a file name" >&2
        exit 2
      fi
      ;;
    -?*)
      echo "omalauncher: $cmd has no option $1 (put -- before a word that starts with -)" >&2
      exit 2
      ;;
    *) words+=("$1") ;;
  esac
  shift
done
set -- "$cmd" ${words[@]+"${words[@]}"}
case $1 in
  location | battery | environment | steps | version | folders) [ $# -eq 1 ] || usage ;;
  ls) [ $# -le 2 ] || usage ;;
  calendar) [ $# -le 2 ] || usage ;;
  sms) [ $# -le 2 ] || { [ $# -ge 4 ] && [ "$2" = send ]; } || usage ;;
  calls) [ $# -le 2 ] || usage ;;
  airpods) [ $# -le 3 ] || usage ;;
  notify)
    [ $# -ge 2 ] && [ $# -le 3 ] && [ -n "$2" ] || usage
    if [ -n "$notify_app" ]; then
      set -- notify --app "$notify_app" "${@:2}"
    elif [ "$2" = --app ] || [ "$2" = -- ]; then
      set -- notify -- "${@:2}"
    fi
    ;;
  share)
    [ $# -ge 2 ] || usage
    args=(share)
    for f in "${@:2}"; do
      if [ ! -f "$f" ]; then
        echo "omalauncher: share: $f isn't a file" >&2
        exit 2
      fi
      args+=("$(absolute "$f")")
    done
    set -- "${args[@]}"
    ;;
  get)
    [ $# -ge 3 ] || usage
    set -- "${@:1:$#-1}" "$(absolute "${!#}")"
    ;;
  put)
    [ $# -ge 3 ] || usage
    args=(put)
    for f in "${@:2:$#-2}"; do
      if [ ! -e "$f" ]; then
        echo "omalauncher: put: no $f" >&2
        exit 2
      fi
      args+=("$(absolute "$f")")
    done
    set -- "${args[@]}" "${!#}"
    ;;
  pick)
    [ $# -le 2 ] || usage
    [ $# -eq 1 ] || set -- pick "$(absolute "$2")"
    ;;
  devices) [ $# -le 5 ] || usage ;;
  appwidgets) [ $# -le 4 ] || usage ;;
  android) [ $# -eq 2 ] || usage ;;
  do) [ $# -ge 2 ] || usage ;;
  mcp)
    if [ $# -eq 1 ]; then
      while IFS= read -r line || [ -n "$line" ]; do
        [ -n "$line" ] || continue
        if out=$("$0" mcp -- "$line"); then
          [ -z "$out" ] || printf '%s\n' "$out"
        elif [[ $line =~ \"id\"[[:space:]]*:[[:space:]]*([0-9]+|\"[^\"]*\") ]]; then
          printf '{"jsonrpc":"2.0","id":%s,"error":{"code":-32603,"message":"the launcher refused or did not answer"}}\n' "${BASH_REMATCH[1]}"
        fi
      done
      exit 0
    fi
    [ $# -eq 2 ] || usage
    ;;
  game) [ $# -ge 3 ] || usage ;;
  screen)
    [ "${2-}" != shot ] || [ $# -ne 3 ] || set -- screen shot "$(absolute "$3")"
    ;;
  # A linked computer's request, from omalauncher-link (ComputerLink.kt); not for agents, so not in the usage.
  link) [ $# -ge 3 ] || usage ;;
  *) usage ;;
esac
if [ ! -d "$inbox" ]; then
  echo "omalauncher: the launcher isn't listening; is it running?" >&2
  exit 4
fi

# bash's own sleep and rm, where it has them, rather than starting them as
# programs: each start is slow under proot.
fast=
enable -f /usr/lib/bash/sleep sleep 2>/dev/null && fast=1
enable -f /usr/lib/bash/rm rm 2>/dev/null

id="${EPOCHREALTIME/./}-$$"
# Each ended by a NUL: a notification's text can span lines. Written in place, not
# moved there: the launcher reads it once it's closed.
printf '%s\0' "$@" >"$inbox/$id.req"

# The launcher says it has the request (.ack) at once; then it is only slow (AirPods
# can take a while to link up).
acked=
ms=0
while :; do
  if [ -f "$inbox/$id.done" ]; then
    reply=
    IFS= read -r -d '' reply <"$inbox/$id.done"
    reply=${reply%$'\n'}
    rm -f "$inbox/$id.done" "$inbox/$id.ack"
    case ${reply%%$'\n'*} in
      ok)
        [ "$reply" = ok ] || printf '%s\n' "${reply#*$'\n'}"
        exit 0
        ;;
      usage:*) code=2 ;;
      denied:*) code=3 ;;
      *) code=1 ;;
    esac
    echo "omalauncher: ${reply#*: }" >&2
    exit $code
  fi
  [ -n "$acked" ] || [ ! -f "$inbox/$id.ack" ] || acked=$ms
  if [ -z "$acked" ] && ((ms >= 5000)); then
    rm -f "$inbox/$id.req"
    echo "omalauncher: the launcher didn't take the request; is it running?" >&2
    exit 4
  fi
  if [ -n "$acked" ] && ((ms - acked >= 120000)); then
    rm -f "$inbox/$id.ack"
    echo "omalauncher: the launcher took the request but didn't answer in 2 minutes" >&2
    exit 4
  fi
  if [ -n "$fast" ] && ((ms < 500)); then
    sleep 0.01
    ((ms += 10))
  else
    sleep 0.1
    ((ms += 100))
  fi
done

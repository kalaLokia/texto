#!/system/bin/sh
component=xyz.kalalokia.texto/.ui.MainActivity
if [ "$#" -eq 0 ]; then
  exec am start -n "$component"
fi
for arg in "$@"; do
  case "$arg" in
    /*) path="$arg" ;;
    *) path="$PWD/$arg" ;;
  esac
  if [ ! -e "$path" ]; then
    touch "$path" || continue
  fi
  path=$(realpath "$path") || continue
  if [ -f "$path" ] && command -v termux-open >/dev/null 2>&1; then
    termux-open --view --chooser --content-type text/plain "$path"
    continue
  fi
  uri=$(printf '%s' "$path" | sed 's/%/%25/g;s/#/%23/g;s/?/%3F/g;s/ /%20/g')
  am start -a android.intent.action.VIEW -n "$component" -d "file://$uri" -t 'text/plain'
done

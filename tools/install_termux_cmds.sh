# GPL-3.0 - Source inside InqTerm (/system/bin/sh) to add all Termux commands to PATH
# Usage:
#   . /path/to/tools/install_termux_cmds.sh
_DIR="$(cd "$(dirname "$0")" && pwd)"
export PATH="$_DIR/termux_cmds:$PATH"
if [ -f "$_DIR/inqbox_aliases.sh" ]; then
  . "$_DIR/inqbox_aliases.sh"
fi
echo "Loaded Termux commands from $_DIR/termux_cmds (GPL-3.0)."
unset _DIR

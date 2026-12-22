# GNU General Public License v3.0 (GPL-3.0)
# Source this file inside InqTerm (/system/bin/sh) to enable inqbox commands:
#   . /path/to/inqbox_aliases.sh

if [ -z "$INQBOX" ]; then
  for _cand in \
    /data/app/*/org.inquisition.term-*/lib/arm64/libinqbox.so \
    /data/app/*/*/org.inquisition.term-*/lib/arm64/libinqbox.so
  do
    if [ -x "$_cand" ]; then
      INQBOX="$_cand"
      break
    fi
  done
  unset _cand
fi

if [ -n "$INQBOX" ] && [ -x "$INQBOX" ]; then
  export INQBOX
  alias inqbox='"$INQBOX"'
  alias inq-help='"$INQBOX" help'
  alias inq-info='"$INQBOX" info'
  alias termux-info='"$INQBOX" info'
  alias inq-pwd='"$INQBOX" pwd'
  alias inq-ls='"$INQBOX" ls'
  alias inq-cat='"$INQBOX" cat'
  alias inq-head='"$INQBOX" head'
  alias inq-wc='"$INQBOX" wc'
  alias inq-echo='"$INQBOX" echo'
  alias inq-mkdir='"$INQBOX" mkdir'
  alias inq-rm='"$INQBOX" rm'
  alias inq-touch='"$INQBOX" touch'
  alias inq-cp='"$INQBOX" cp'
  alias inq-env='"$INQBOX" env'
  alias inq-clear='"$INQBOX" clear'
else
  echo "inqbox_aliases.sh: libinqbox.so not found (set INQBOX manually)" >&2
fi

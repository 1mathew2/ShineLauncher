#!/data/data/com.termux/files/usr/bin/bash
set -e
git config --global credential.helper store
z=$(ls -t ~/storage/downloads/ShineLauncher*.zip | head -1)
echo "Using $z"
unzip -oq "$z" -d ~
cd ~/ShineLauncher
git add .
git commit -m "update" || true
git push
echo "Done. Wait about 2 minutes, then open the latest release on GitHub."

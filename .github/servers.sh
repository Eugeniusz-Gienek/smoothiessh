#!/bin/bash
# An SSH server for the tests, on the computer the emulator runs on. From inside, that one is 10.0.2.2
# Port 2222, user "tester" with the password "a secret"
set -eu
sudo apt-get update -qq
sudo apt-get install -y -qq openssh-server nano python3-pil fish age tmux dropbear-bin > /dev/null
sudo useradd -m -s /bin/bash tester && echo 'tester:a secret' | sudo chpasswd
echo 'tester ALL=(ALL) NOPASSWD: ALL' | sudo tee /etc/sudoers.d/tester > /dev/null
echo 'PS1="\[\e[32m\]\u@kitchen\[\e[0m\]:\[\e[34m\]\w\[\e[0m\]\$ "' | sudo tee -a /home/tester/.bashrc > /dev/null
sudo touch /home/tester/.hushlogin
# A folder where only this one file may be changed, and nothing created
sudo mkdir -p /srv/closed /run/sshd
echo old | sudo tee /srv/closed/mine.txt > /dev/null
sudo chown tester: /srv/closed/mine.txt
sudo ssh-keygen -A > /dev/null
# For JuiceSSH: one who never had a key, one with another key and without a new line at the end of the file, and one who
# may not change it
sudo useradd -m -s /bin/bash anna
sudo useradd -m -s /usr/bin/fish filip
sudo useradd -m -s /bin/bash olek
# Without a password, this server doesn't let anybody in at all
for user in anna filip olek; do echo "$user:$(head -c 12 /dev/urandom | base64)" | sudo chpasswd; done
ssh-keygen -q -t ed25519 -N '' -C laptop -f /tmp/laptop
sudo install -d -m 700 -o filip -g filip /home/filip/.ssh
printf '%s' "$(cat /tmp/laptop.pub)" | sudo tee /home/filip/.ssh/authorized_keys > /dev/null
sudo chown filip: /home/filip/.ssh/authorized_keys && sudo chmod 600 /home/filip/.ssh/authorized_keys
sudo install -d -m 755 /home/olek/.ssh && sudo cp /tmp/laptop.pub /home/olek/.ssh/authorized_keys
sudo setsid nohup python3 .github/juicessh.py > /tmp/juicessh.log 2>&1 < /dev/null &
sudo tee /etc/ssh/test > /dev/null <<'SSH'
Port 2222
Port 2224
HostKey /etc/ssh/ssh_host_ed25519_key
HostKey /etc/ssh/ssh_host_rsa_key
Subsystem sftp internal-sftp
PasswordAuthentication yes
KbdInteractiveAuthentication no
UsePAM no
MaxStartups 100
PidFile /run/sshd-test.pid
SSH
sudo /usr/sbin/sshd -f /etc/ssh/test -E /tmp/sshd.log
# And a small one, as on many routers
sudo mkdir -p /etc/dropbear
sudo setsid nohup dropbear -R -F -E -p 2225 > /tmp/dropbear.log 2>&1 < /dev/null &
sleep 2
sudo ss -ltnp | grep -E ':(2222|2225) '

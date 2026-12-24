#!/bin/bash
# An SSH server for the tests, on the computer the emulator runs on. From inside, that one is 10.0.2.2
# Port 2222, user "tester" with the password "a secret"
set -eu
sudo apt-get update -qq
sudo apt-get install -y -qq openssh-server nano python3-pil > /dev/null
sudo useradd -m -s /bin/bash tester && echo 'tester:a secret' | sudo chpasswd
echo 'tester ALL=(ALL) NOPASSWD: ALL' | sudo tee /etc/sudoers.d/tester > /dev/null
echo 'PS1="\[\e[32m\]\u@kitchen\[\e[0m\]:\[\e[34m\]\w\[\e[0m\]\$ "' | sudo tee -a /home/tester/.bashrc > /dev/null
sudo touch /home/tester/.hushlogin
# A folder where only this one file may be changed, and nothing created
sudo mkdir -p /srv/closed /run/sshd
echo old | sudo tee /srv/closed/mine.txt > /dev/null
sudo chown tester: /srv/closed/mine.txt
sudo ssh-keygen -A > /dev/null
sudo tee /etc/ssh/test > /dev/null <<'SSH'
Port 2222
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
sudo ss -ltnp | grep ':2222 '

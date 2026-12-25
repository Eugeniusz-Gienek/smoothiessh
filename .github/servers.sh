#!/bin/bash
# An SSH server for the tests, on the computer the emulator runs on. From inside, that one is 10.0.2.2
# Port 2222, user "tester" with the password "a secret"
set -eu
sudo apt-get update -qq
sudo apt-get install -y -qq openssh-server nano python3-pil fish age tmux dropbear-bin mc mosh inetutils-telnetd curl > /dev/null
sudo useradd -m -s /bin/bash tester && echo 'tester:a secret' | sudo chpasswd
echo 'tester ALL=(ALL) NOPASSWD: ALL' | sudo tee /etc/sudoers.d/tester > /dev/null
echo 'PS1="\[\e[32m\]\u@kitchen\[\e[0m\]:\[\e[34m\]\w\[\e[0m\]\$ "' | sudo tee -a /home/tester/.bashrc > /dev/null
sudo touch /home/tester/.hushlogin
# How the colours of the terminal look
sudo tee /usr/local/bin/colours > /dev/null <<'SH'
#!/bin/bash
clear
e() { printf '%b' "$*\\e[0m"; }
e "\\e[32mme@kitchen"; e ":"; e "\\e[34m~/site"; e '$ ls\n'
e "\\e[1;34mconf  "; e "\\e[1;32mrun.sh  "; e "\\e[1;36mlink  "; e "\\e[1;31mold.tar.gz\n"
e "\\e[31m- listen 80;\n"; e "\\e[32m+ listen 443;\n"; e "\\e[36m@@ -1,5 +1,5 @@ "; e "\\e[90m# a comment\n"
for i in 0 1 2 3 4 5 6 7; do e "\\e[3${i}m $i  "; done; e "\\n"
for i in 0 1 2 3 4 5 6 7; do e "\\e[9${i}m $i  "; done; e "\\n"
for i in 0 1 2 3 4 5 6 7; do e "\\e[4${i};30m $i  "; done; e "\\n"
for i in 0 1 2 3 4 5 6 7; do e "\\e[4${i};97m $i  "; done; e "\\n"
e "\\e[91merror: "; e "something went wrong\n"; e "\\e[93mwarning: "; e "\\e[1mbut not much\n"
e "\\e[42;30m[phone] 0:bash*      12:00 \n"
SH
sudo chmod +x /usr/local/bin/colours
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
# For sudo in the file manager: tester needs no password for it, berta does, and carl may not do that at all
for user in berta carl; do sudo useradd -m -s /bin/bash $user; echo "$user:a secret" | sudo chpasswd; done
echo 'berta ALL=(ALL) ALL' | sudo tee /etc/sudoers.d/berta > /dev/null
echo 'only for root' | sudo install -m 600 /dev/stdin /root/secret.txt
# A page that's only open behind the server
mkdir -p /tmp/page && echo 'a page behind the server' > /tmp/page/index.html
setsid nohup python3 -m http.server 8088 --bind 127.0.0.1 --directory /tmp/page > /tmp/page.log 2>&1 < /dev/null &
# And one with Telnet, as in the old days
sudo setsid nohup systemd-socket-activate --inetd -a -l 2323 "$(command -v telnetd || echo /usr/sbin/telnetd)" > /tmp/telnetd.log 2>&1 < /dev/null &
sleep 2
command -v mosh-server
sudo ss -ltnp | grep -E ':(2222|2225|2323|8088) '

import subprocess

proc = subprocess.Popen(
    ['java', '-cp', 'target/classes', 'Main'],
    stdin=subprocess.PIPE,
    stdout=subprocess.PIPE,
    stderr=subprocess.PIPE,
    text=True,
)
cmd = 'cmd.exe /c "echo 1 & echo 2 & echo 3" | findstr .\nexit\n'
out, err = proc.communicate(cmd, timeout=10)
print('STDOUT:')
print(out)
print('STDERR:')
print(err)

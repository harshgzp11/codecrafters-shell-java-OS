import subprocess
from pathlib import Path

root = Path('.')
file1 = root / 'test_tail_input.txt'
file1.write_text('1. blueberry pear\n2. mango strawberry\n3. orange grape\n')
proc = subprocess.Popen(
    ['java', '-cp', 'target/classes', 'Main'],
    stdin=subprocess.PIPE,
    stdout=subprocess.PIPE,
    stderr=subprocess.PIPE,
    text=True
)
commands = []
commands.append('tail -f ' + str(file1.resolve()) + ' | head -n 5\n')
commands.append('exit\n')
input_text = ''.join(commands)
out, err = proc.communicate(input_text, timeout=10)
print('STDOUT:')
print(out)
print('STDERR:')
print(err)

// Usage from the project root: node tests/audio/run.cjs [pcm|thread]
// Requires Node.js and JDK 17+. No Android SDK, network or attached phone.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { execFileSync } = require('node:child_process');

const suite = process.argv[2] || 'all';
if (!['all', 'thread', 'pcm'].includes(suite)) throw Error('Use pcm, thread or all');
const source = path.resolve(__dirname, '../../app/src/main/java/cn/smallcircle/recorder');
const root = fs.realpathSync(os.tmpdir());
const tmp = fs.mkdtempSync(path.join(root, 'circle-audio-test-'));
const options = { cwd: tmp, stdio: 'inherit', windowsHide: true, timeout: 30000 };

try {
    const files = [path.join(source, 'PcmMixer.java')];
    const tests = [];
    if (suite !== 'thread') tests.push('PcmTest');
    if (suite !== 'pcm') {
        tests.push('ThreadTest');
        files.push(path.join(source, 'RecorderAudio.java'));
        // Compile unmodified production sources against local, test-only doubles.
        for (const [name, body] of Object.entries(require('./stubs.cjs'))) {
            const index = name.lastIndexOf('.');
            const filename = name.slice(index + 1) + '.java';
            fs.writeFileSync(path.join(tmp, filename),
                'package ' + name.slice(0, index) + ';\nimport java.nio.*;\npublic ' + body + '\n');
            files.push(filename);
        }
    }
    for (const test of tests) files.push(path.join(__dirname, test + '.java'));
    execFileSync('javac', ['--release', '17', '-encoding', 'UTF-8', '-d', '.', ...files], options);
    for (const test of tests) {
        execFileSync('java', ['-ea', '-cp', '.', 'cn.smallcircle.recorder.' + test], options);
    }
} finally {
    if (fs.realpathSync(tmp) !== tmp || path.dirname(tmp) !== root ||
        !path.basename(tmp).startsWith('circle-audio-test-')) {
        throw Error('Unexpected test directory');
    }
    fs.rmSync(tmp, { recursive: true, maxRetries: 3 });
}

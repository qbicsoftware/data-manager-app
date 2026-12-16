#!/usr/bin/env node
/**
 * A stand-in for the news content repository.
 *
 * WHY THIS EXISTS
 *   The landing page reads its news from a JSON feed published outside the
 *   application's release cycle -- that is the whole point of the design: an
 *   announcement must not require a build, a release or a deployment. Proving
 *   that claim needs a feed whose contents can change while the application is
 *   running, which a URL on the public internet cannot give you in a rehearsal.
 *
 *   This serves one file from disk. Edit the file, wait for the refresh
 *   interval, reload the page, and you have tested the claim end to end:
 *   content changed, the jar did not.
 *
 * WHAT IT IS NOT
 *   Not the content repository, not a renderer, and not a security boundary. It
 *   reads one path on loopback and writes no cache headers. It exists for a
 *   local mock-up.
 *
 * USAGE
 *   node feed-server.js --file <path> --port 48099
 */
const http = require('http');
const fs = require('fs');

function parseArgs(argv) {
  const out = {};
  for (let i = 2; i < argv.length; i += 2) {
    out[argv[i].replace(/^--/, '')] = argv[i + 1];
  }
  return out;
}

const args = parseArgs(process.argv);
const FILE = args.file;
const PORT = Number(args.port || 48099);
const HOST = '127.0.0.1';

if (!FILE) {
  console.error('feed-server: --file is required');
  process.exit(1);
}

const server = http.createServer((req, res) => {
  // Only the one document. A browser asking for /favicon.ico must not be a 500.
  if (req.url !== '/index.json' && req.url !== '/') {
    res.writeHead(404, { 'content-type': 'text/plain' });
    res.end('not found\n');
    return;
  }

  let body;
  try {
    // Read on every request, never cached: the file changing underneath is the
    // feature. A cached copy would make an edit invisible and the test a lie.
    body = fs.readFileSync(FILE);
  } catch (error) {
    // A missing file is the "feed is down" rehearsal, so it answers 500 loudly
    // rather than pretending to be an empty feed. The application must keep the
    // entries it already has; that is the behaviour worth watching for.
    res.writeHead(500, { 'content-type': 'text/plain' });
    res.end('feed file unreadable: ' + error.message + '\n');
    console.error('feed-server: cannot read ' + FILE + ': ' + error.message);
    return;
  }

  res.writeHead(200, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
  });
  res.end(body);
  console.log(new Date().toISOString() + ' ' + req.method + ' ' + req.url + ' ' + body.length + ' bytes');
});

server.listen(PORT, HOST, () => {
  console.log('serving ' + FILE + ' on http://' + HOST + ':' + PORT + '/index.json');
});

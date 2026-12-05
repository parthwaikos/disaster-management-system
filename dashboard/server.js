const express = require('express');
const path = require('path');
const os = require('os');

const app = express();
function resolvePort(raw) {
  const parsed = Number(raw);
  if (Number.isInteger(parsed) && parsed >= 1 && parsed <= 65535) return parsed;
  return 3001;
}
const PORT = resolvePort(process.env.PORT);
const HOST = process.env.HOST || '0.0.0.0';

app.use(express.static(path.join(__dirname, 'public')));

app.listen(PORT, HOST, () => {
  const lanAddresses = Object.values(os.networkInterfaces())
    .flat()
    .filter((entry) => entry && entry.family === 'IPv4' && !entry.internal)
    .map((entry) => `http://${entry.address}:${PORT}`);

  console.log(`Disaster Command Dashboard running at http://localhost:${PORT}`);
  for (const address of lanAddresses) {
    console.log(`  on this LAN: ${address}`);
  }
});

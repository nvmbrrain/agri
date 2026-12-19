import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

/**
 * Create a consistent backup of the encrypted-message database and the
 * encrypted media blobs. The server never holds plaintext messages or media.
 */
export function runBackup(db, dataDir, keep = 7) {
  const backupsDir = path.join(dataDir, 'backups');
  fs.mkdirSync(backupsDir, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  const outDir = path.join(backupsDir, `backup-${stamp}`);
  fs.mkdirSync(outDir, { recursive: true });
  const dbOut = path.join(outDir, 'agri.db');
  const escaped = dbOut.replace(/'/g, "''");
  db.exec(`VACUUM INTO '${escaped}'`);
  const mediaDir = path.join(dataDir, 'media');
  if (fs.existsSync(mediaDir)) {
    fs.cpSync(mediaDir, path.join(outDir, 'media'), { recursive: true });
  }
  fs.writeFileSync(
    path.join(outDir, 'backup.json'),
    JSON.stringify({ createdAt: new Date().toISOString(), kind: 'agri-encrypted-backup' }, null, 2),
  );
  const dirs = fs
    .readdirSync(backupsDir, { withFileTypes: true })
    .filter((d) => d.isDirectory() && d.name.startsWith('backup-'))
    .map((d) => d.name)
    .sort();
  while (dirs.length > keep) {
    const old = dirs.shift();
    fs.rmSync(path.join(backupsDir, old), { recursive: true, force: true });
  }
  return outDir;
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) {
  const dataDir = path.resolve(process.env.AGRI_DATA_DIR || process.env.DATA_DIR || './data');
  fs.mkdirSync(dataDir, { recursive: true });
  const db = new DatabaseSync(path.join(dataDir, 'agri.db'));
  const out = runBackup(db, dataDir);
  db.close();
  console.log(`Backup written to ${out}`);
}

// Deletes a player who asked for it by email. Usage: node src/delete-player.ts <join code> <name in the cell block>
import { existsSync } from "node:fs";
import { parseCode, parseName } from "./blocks.ts";
import { Store } from "./store.ts";

const code = parseCode(process.argv[2]);
const name = parseName(process.argv[3]);
const path = process.env.DB_PATH ?? "vankilapako.db";
if (!code || !name || !existsSync(path)) {
  console.error("Usage: node src/delete-player.ts <join code> <name>, with DB_PATH pointing to the database");
  process.exit(2);
}
const store = new Store({ path });
const deleted = store.deleteMember(code, name);
store.close();
console.log(deleted ? `Deleted ${name}` : `No ${name} in a cell block with that code`);
process.exitCode = deleted ? 0 : 1;

// Stands in for the D1 database when the Worker runs under Node.
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

export function localDb(path = ":memory:") {
  const sqlite = new DatabaseSync(path);
  sqlite.exec(readFileSync(new URL("./schema.sql", import.meta.url), "utf8"));
  const statement = (sql, args = []) => ({
    bind: (...values) => statement(sql, values),
    first: async () => sqlite.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: sqlite.prepare(sql).all(...args) }),
    run: async () => sqlite.prepare(sql).run(...args),
  });
  return { batch: (list) => Promise.all(list.map((one) => one.run())), prepare: (sql) => statement(sql), exec: (sql) => sqlite.exec(sql) };
}

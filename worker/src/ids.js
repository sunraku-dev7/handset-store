// Some apps got a new id in 2.0.4. Phones on either side of that release must see the same votes and
// blog tags, so the database keeps the first id and answers carry both.
import { RENAMED } from "./renamed.js";

const FIRST = Object.fromEntries(Object.entries(RENAMED).map(([first, now]) => [now, first]));

/** The id the database knows an app by. */
export const storedId = (id) => FIRST[id] ?? id;

/** Every id phones may know these apps by. */
export const everyId = (ids) => [...new Set(ids.map(storedId).flatMap((id) => (RENAMED[id] ? [id, RENAMED[id]] : [id])))];

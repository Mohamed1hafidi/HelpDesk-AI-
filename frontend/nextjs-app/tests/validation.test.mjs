import test from "node:test";
import assert from "node:assert/strict";
import {
  getAllowedNextStatuses,
  validateEmail,
  validateTicketInput,
} from "../src/lib/validation.mjs";

test("validateEmail accepts valid emails and rejects invalid ones", () => {
  assert.equal(validateEmail("sara@helpdesk.local"), true);
  assert.equal(validateEmail("  karim.benali@univ.ma "), true);
  assert.equal(validateEmail("pas-un-email"), false);
  assert.equal(validateEmail(""), false);
  assert.equal(validateEmail(null), false);
});

test("validateTicketInput accepts valid title and description", () => {
  const result = validateTicketInput({
    title: "Coupure VPN critique",
    description: "Impossible d'accéder au serveur Git depuis ce matin.",
  });
  assert.equal(result.valid, true);
  assert.deepEqual(result.errors, {});
});

test("validateTicketInput rejects short title or short description", () => {
  const result = validateTicketInput({
    title: "Bug",
    description: "Court",
  });
  assert.equal(result.valid, false);
  assert.ok(result.errors.title);
  assert.ok(result.errors.description);
});

test("getAllowedNextStatuses blocks ordinary transitions from CLOSED", () => {
  assert.deepEqual(getAllowedNextStatuses("CLOSED"), []);
  assert.deepEqual(getAllowedNextStatuses("RESOLVED"), ["CLOSED", "IN_PROGRESS"]);
});

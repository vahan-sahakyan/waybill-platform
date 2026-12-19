# 5. Payments are matched under one lock per declaration

## Problem
A declaration is paid when the bank's payments add up to the duty. The bank repeats callbacks, loses them, splits payments, and can be faster than our own `declaration.assessed` event.

Two transactions that each add a row and then check the sum do not see each other's row. Both find it incomplete, both commit, and the declaration is never paid.

## Decision
`Payments.owe` and `Payments.receive` do the same three things in one transaction:

1. Take `pg_advisory_xact_lock` for the declaration id
2. Save their own row. The bank's reference is the primary key, so a repeated callback adds nothing
3. Mark the declaration as paid if the sum is complete and it was not paid yet, and only then add `duty.paid` to the outbox

Order does not matter: whoever comes last completes it.

Callbacks that never come are filled in from the bank's nightly statement, through the same method. All other differences are only reported.

## Why not
| Option | Problem |
|---|---|
| `SELECT ... FOR UPDATE` on `due` | The row may not exist yet |
| `SERIALIZABLE` | Correct, but every caller has to retry |
| Reject payments for unknown declarations | Relies on the bank trying again at the right time |

## Cost
- Payments for one declaration wait for each other. Different declarations do not, apart from rare hash collisions
- An overpaid declaration is released and shows up in the report. Paying back is manual

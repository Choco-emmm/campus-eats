# Domain Docs

This is a single-context repo with `GLOSSARY.md` and `docs/adr/` at the repo root.

## Before exploring, read these

- **`GLOSSARY.md`**: canonical domain vocabulary and avoided synonyms.
- **`docs/adr/`**: architectural decisions relevant to the area you are touching.

## Use the glossary's vocabulary

When naming a domain concept (issue titles, types, UI copy, test names, refactor proposals), use the term defined in `GLOSSARY.md`. If a needed concept is missing, note the gap for `/domain-modeling` rather than inventing ad-hoc synonyms.

## Flag ADR conflicts

Surface any contradiction with an existing ADR explicitly rather than silently overriding:

> _Contradicts ADR-0002 (...), worth reopening because…_

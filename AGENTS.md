# Project Agent Instructions

This repository uses documentation-driven development. Treat `docs/obsidian/` as part of the product and as the durable handoff mechanism between engineers and AI agents.

Start with [[AI Operating System/Agent Guide]], then read [[Workspace/Session Handoff]] and [[Workspace/Next Tasks]]. The operating system is intentionally technology-agnostic; project-specific facts belong in architecture and module notes.

## Before making a change

1. Read relevant source and documentation in `docs/obsidian/`.
2. Read `docs/obsidian/Workspace/Session Handoff.md` and `Next Tasks.md`.
3. Prefer updating an existing document over creating a duplicate.

## During implementation

- Keep changes focused and follow conventions established in the relevant module. Do not document or add technology absent from this repository.
- Record newly discovered technical debt, missing tests, TODOs, risks, and improvements in `Workspace/Next Tasks.md`.
- Update documentation whenever code, build configuration, public interfaces, architecture, testing, security, performance, or application flow changes.
- Explain intent, trade-offs, limitations, and alternatives--not only current behavior. Use Mermaid only when it materially improves understanding.
- Use standard Markdown compatible with Obsidian. Every knowledge-base document needs concise YAML front matter and should use wiki links where helpful.

## Documentation structure

Documentation belongs only under `docs/obsidian/`. Use `Architecture`, `Modules`, `Features`, `API`, `Platform`, `Data`, `Testing`, `Performance`, `Security`, `Troubleshooting`, `ADR`, `Workspace`, and `Roadmap` only when relevant.

Create or update an ADR for a material architectural decision. Add troubleshooting notes for investigated or fixed defects. Document public APIs with purpose, inputs, outputs, errors, and examples.

## Completion checklist

Do not mark an implementation task complete until code and relevant documentation are synchronized, workspace memory is updated, and applicable tests have run.

At the end of every completed task:

1. Overwrite `Workspace/Last Task.md`.
2. Add a newest-first entry to `Workspace/Task History.md`.
3. Update `Workspace/Next Tasks.md`, removing completed work and adding discoveries.
4. Review `Open Questions.md`, `Pending Decisions.md`, and `Blockers.md`.
5. Update `Workspace/Current Sprint.md` and `Session Handoff.md` with a practical continuation point.

See [[AI Operating System/Agent Guide]] for the complete system and [[Workspace/Session Handoff]] for current project state.

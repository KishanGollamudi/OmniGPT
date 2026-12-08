# Security Policy

## Reporting a vulnerability

Please report suspected security vulnerabilities privately by emailing
[gnmskishan@gmail.com](mailto:gnmskishan@gmail.com). Include the affected
version or commit, the impact, and concise reproduction steps. Please do not
open a public issue or disclose a vulnerability publicly before coordinating a
fix. Do not include real credentials, personal data, or sensitive production
information in a report.

We will acknowledge reports and work with the reporter on a reasonable
disclosure timeline. This project is maintained on a best-effort basis, so
please allow time for a response.

## Secrets and environment files

- Never commit API keys, access keys, passwords, authentication secrets,
  session tokens, private keys, or other credentials.
- Keep `.env` and other environment-specific files local and untracked. Use
  deployment environment settings or a secrets manager; `.env.example` may
  contain placeholders only.
- Do not put credentials in screenshots, logs, issue or pull request text, or
  sample configuration.
- If a credential is exposed, revoke or rotate it immediately. Removing it
  from the latest commit is not sufficient if it remains in Git history.
- Keep CI permissions minimal, and never expose deployment secrets to
  untrusted pull request code.

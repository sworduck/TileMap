# Security policy

## Scope

TileMap is in development. Please identify the exact revision or local snapshot in a report. There are no maintained release branches yet. Reports about the six modules, sample applications and build tooling are welcome.

## Report privately

On the project's GitHub repository, use **Security → Report a vulnerability** if available. [GitHub's private reporting instructions](https://docs.github.com/en/code-security/security-advisories/guidance-on-reporting-and-writing-information-about-vulnerabilities/privately-reporting-a-security-vulnerability) describe the process.

If the repository is private or that option is missing, contact the maintainer through the private channel where you received the build. If you have no private contact, ask for one without describing the vulnerability. Keep technical details out of public issues, discussions and pull requests.

Include the module, platform, version, affected configuration, impact and minimal reproduction using synthetic data. Redact credentials, headers, URLs with query parameters, coordinates, device identifiers and account-specific cache paths. Please keep private archives and raw location traces off public file hosts.

## Integration checklist

- Choose trusted tile endpoints and preserve the platform's certificate and hostname checks. Keep privileged credentials out of application bundles and logs.
- Separate cache namespaces when the dataset or access scope changes. Apply the app's retention policy to downloaded tiles and editor drafts.
- Test malformed tiles and archive errors with local fixtures. Use app-private storage for sensitive maps.
- Ask for the location access the feature needs and handle denial. Moving an online map to a location can reveal the area through tile requests.

See [compatibility and known limitations](docs/compatibility.md) and the [dependency inventory](docs/dependencies.csv).

# models

Versioned artifacts: `<model>/<version>/` holds XGBoost boosters in XGBoost's own JSON format (no pickle) and a
`metadata.json` with dataset fingerprint, split, parameters, test metrics and limitations. `<model>/LATEST`
names the version the service loads. Retrain with the scripts in `training/`; each run writes a new version.

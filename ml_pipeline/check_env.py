import sys

print(f"Python: {sys.version}", flush=True)

for pkg in ["sklearn", "numpy", "scipy", "xgboost", "joblib", "tensorflow"]:
    try:
        mod = __import__(pkg)
        print(f"AVAILABLE: {pkg} version {getattr(mod, '__version__', 'unknown')}", flush=True)
    except ImportError:
        print(f"MISSING: {pkg}", flush=True)
    except Exception as e:
        print(f"ERROR on {pkg}: {e}", flush=True)

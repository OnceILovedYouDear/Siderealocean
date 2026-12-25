# Siderealocean NOTICE

Siderealocean
Copyright 2026 Siderealocean Contributors

This product's original source code is licensed under the Apache License,
Version 2.0 (see [LICENSE](LICENSE)).

---

## Third-Party Components & Separate Licenses

The third-party binary artifacts bundled under `app/libs/` and declared Gradle
dependencies are **NOT** covered by Siderealocean's Apache License 2.0 and
remain governed by their respective upstream licenses:

1. **AstraIsland Official Public SDK (`app/libs/astraisland-sdk-0.1.3.aar`)**
   - Required Notice: `Copyright 2026 MuYuanXing / AstraIsland`
   - Upstream: <https://astraflow.cc/island/> / `MuYuanXing/AstraIsland-Developers`
   - License: **PolyForm Noncommercial License 1.0.0** (<https://polyformproject.org/licenses/noncommercial/1.0.0>)
   - **Important**: Strictly for **noncommercial use only**. Any commercial use
     of builds incorporating this AAR requires separate permission from its
     copyright holder (or removing the `astraisland-sdk` dependency and using
     only Siderealocean's standalone Apache-2.0 overlay engine).

2. **libxposed (`app/libs/libxposed-api-102.jar`, `app/libs/libxposed-interface-102.jar`)**
   - Upstream: <https://github.com/libxposed/libxposed>
   - License: **Apache License, Version 2.0** (<https://www.apache.org/licenses/LICENSE-2.0>)

3. **Kotlin Standard Library (`org.jetbrains.kotlin:kotlin-stdlib`)**
   - License: **Apache License, Version 2.0** (<https://www.apache.org/licenses/LICENSE-2.0>)

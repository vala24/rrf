# Результаты проверок MVP

| Проверка | Результат |
|---|---|
| Java-модуль Crypto: генерирование и расшифровка AES-GCM | PASS |
| Java Crypto: неверный ключ и изменение magic, соли, nonce, ciphertext/tag | PASS |
| Python cryptography: независимое чтение Java-формата (только вымышленные данные) | PASS |
| Java Navigation: HTTPS origin, порты, отказ userinfo и опасных схем, поиск | PASS |
| Генератор Java: 24 символа | PASS |
| JS заполнение: допустимая форма и отказ для неверной схемы/origin/порта, GET, iframe, внешнего action и нескольких полей | PASS |
| Node.js: синтаксис chrome.html и fill.js | PASS |
| JDK compiler API parse: синтаксис 5 Java-файлов | PASS |
| TOML (Cargo), YAML (CI), XML (Android resources) | PASS |
| Cargo test / cargo build | НЕ ЗАПУЩЕНЫ: отсутствует Rust/Cargo |
| Gradle assembleDebug | НЕ ЗАПУЩЕНА: отсутствуют Gradle и Android SDK |
| UI / установка / TLS и IPC в Windows, Linux и Android | НЕ ПРОВЕРЕНЫ: требуется сборка и запуск |
| Аудит безопасности | НЕ ПРОВЕДЁН |

Проверку Java Crypto/Navigation можно повторить через `bash scripts/test-java.sh`,
сценарии заполнения через `node scripts/test-fill.cjs`. Сборка с CI предусмотрена,
но не запускалась в этой среде. Не используйте настоящий пароль в тестах.

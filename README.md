# SelyuxKit 1.0.0

Plugin kit untuk SelyuxSmp. Paper 1.21.x, Java 21.

## Build
- GitHub: upload semua file (termasuk `.github/workflows/build.yml`), buka tab Actions, ambil artifact `SelyuxKit-jar`.
- Lokal: `mvn clean package` -> `target/SelyuxKit-1.0.0.jar`

## Pasang
1. Taruh jar di `plugins/`, restart server.
2. Edit `plugins/SelyuxKit/kits.yml` (13 kit starter sudah ada) atau pakai `/kit create`.

## Command
| Command | Fungsi | Permission |
|---|---|---|
| `/kit` | buka menu | selyuxkit.use (default semua) |
| `/kit claim <kit>` / `/kit preview <kit>` | ambil / lihat isi kit | selyuxkit.use |
| `/kit give <kit> <player>` | kasih kit tanpa cooldown | selyuxkit.admin |
| `/kit reset <kit\|all> <player>` | reset cooldown | selyuxkit.admin |
| `/kit create <id> [cooldownDetik]` | simpan isi inventory jadi kit (timpa isi kit lama) | selyuxkit.admin |
| `/kit delete <kit>` / `/kit reload` / `/kit list` | kelola | selyuxkit.admin |

Akses kit: `selyuxkit.kit.<id>` (contoh `selyuxkit.kit.donatur`), atau `selyuxkit.kit.*` untuk semua.
Kit dengan `require-permission: false` (contoh `free-kit`) bisa diambil semua orang.
Klik kiri = ambil kit, klik kanan = preview.

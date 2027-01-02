# Changelog

## [0.0.26-beta.5](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.26-beta.4...v0.0.26-beta.5) (2027-01-02)


### Bug Fixes

* stop report loop, show swap-failure card, steadier IP rotation ([4b1112f](https://github.com/lippeziny/cl0udly-mobile/commit/4b1112f5e531b578e6958b84a9b6cf4694c7115e))

## [0.0.26-beta.4](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.26-beta.3...v0.0.26-beta.4) (2027-01-01)


### Features

* multi-address paired phones with automatic failover + remote status ui + fix icon ([b2f9f20](https://github.com/lippeziny/cl0udly-mobile/commit/b2f9f206b1028b1e4a7179264122e7d1c12f3e56))


### Bug Fixes

* gate copilot model fallback on auto-switch preference; remote task http failover ([6ab7e7f](https://github.com/lippeziny/cl0udly-mobile/commit/6ab7e7fa1f16ee5fb2acd9b4eb836ac146607d93))
* memory sync status pair precedence ([db09f89](https://github.com/lippeziny/cl0udly-mobile/commit/db09f89ca072ae9684029585ecf3bb8794bee35b))

## [0.0.26-beta.3](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.26-beta.2...v0.0.26-beta.3) (2026-12-30)


### Bug Fixes

* **egress:** IP ring counts the tokens the free models used on the IP, not the clock ([c88fe7d](https://github.com/lippeziny/cl0udly-mobile/commit/c88fe7d94dcf7fd83d4e38e290926a3d666d5eac))
* **egress:** keep the ring's pref and catalog lookups safe before the app is up ([591f9b5](https://github.com/lippeziny/cl0udly-mobile/commit/591f9b5d4d50357251757e345ccafb4265a91ea1))

## [0.0.26-beta.2](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.26-beta.1...v0.0.26-beta.2) (2026-12-30)


### Features

* sync upstream v0.0.5 beta-3 ([09182a8](https://github.com/lippeziny/cl0udly-mobile/commit/09182a83ca168e309b50e0d5bc0c9e8cd699354c))


### Bug Fixes

* **chat:** start the watcher with its ask and epoch when the send drops after the server took it ([d8cf3ae](https://github.com/lippeziny/cl0udly-mobile/commit/d8cf3ae7d2106dfef741eef73e0e279a55efe3f9))

## [0.0.26-beta.1](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.25...v0.0.26-beta.1) (2026-12-29)


### Features

* **report:** shake-to-report screen, beta release channel, steady per-chat WARP lanes ([7031362](https://github.com/lippeziny/cl0udly-mobile/commit/7031362387f42620a47eb3cff94b6b3d73880533))

## [0.0.25](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.24...v0.0.25) (2026-12-29)


### Bug Fixes

* **chat:** a newer send cancels the older start watch ([99949d4](https://github.com/lippeziny/cl0udly-mobile/commit/99949d4ca38bdc179f36c0a9da28e84189b8cf00))
* **chat:** stop prompts stranded when the previous loop is still closing ([f4f8895](https://github.com/lippeziny/cl0udly-mobile/commit/f4f8895ee65fe85d7b43a72432e9177e2f251bf4))
* **chat:** stop prompts stranded while the previous loop is closing ([bb65f35](https://github.com/lippeziny/cl0udly-mobile/commit/bb65f350ef9a04c1aaece3732a8fed426852eb6c))

## [0.0.24](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.23...v0.0.24) (2026-12-29)


### Features

* **egress:** per-chat limit tracking in the IP ring, with percent inside and values past 100% ([de77d35](https://github.com/lippeziny/cl0udly-mobile/commit/de77d35b0e8e97a48f80248fd977c6c8b14bbe8b))

## [0.0.23](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.22...v0.0.23) (2026-12-29)


### Bug Fixes

* **chat:** show the refusal when a model switch cannot start ([e3ff955](https://github.com/lippeziny/cl0udly-mobile/commit/e3ff955c90c7ee3a6d6ab7426595b9cbf4880de1))
* **ui:** bound long prompt fields and pin Save in the agent sheet ([b2c2d5f](https://github.com/lippeziny/cl0udly-mobile/commit/b2c2d5f99c7eb409363c71eff20449920a34eab9))


### Performance

* cache lane map, hoist phone-control regexes; translate share notices ([b1460e7](https://github.com/lippeziny/cl0udly-mobile/commit/b1460e7c6a823bab9237c66022dd4d7d28cfa67f))


### Continuous Integration

* keep missing translations from blocking the unit tests ([bec177d](https://github.com/lippeziny/cl0udly-mobile/commit/bec177da7701afc33c443728b683cd6534220c32))

## [0.0.22](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.21...v0.0.22) (2026-12-29)


### Features

* sync upstream v0.0.5 beta-2 fix-2 without dropping fork changes ([4e2078c](https://github.com/lippeziny/cl0udly-mobile/commit/4e2078cdd4f147a89c3453dc8d2f02cd0086a151))

## [0.0.21](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.20...v0.0.21) (2026-12-29)


### Features

* **remote:** pick agent, model, effort and skills in remote chats; peer meta endpoint ([ea43ff9](https://github.com/lippeziny/cl0udly-mobile/commit/ea43ff9d79034c7970d8ae27eeb9c68037754de6))

## [0.0.20](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.19...v0.0.20) (2026-12-29)


### Features

* **remote:** full chat actions and attachments on paired phones; scheduling on another phone and richer schedule options ([36b6378](https://github.com/lippeziny/cl0udly-mobile/commit/36b637842f14b4c7f88736f5f26dd279e77b055a))


### Bug Fixes

* SmallButton has no enabled param ([c4bb21c](https://github.com/lippeziny/cl0udly-mobile/commit/c4bb21ced14d5bfc53513f859e8888651bfd5034))

## [0.0.19](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.18...v0.0.19) (2026-12-28)


### Features

* **egress:** different exit IP per chat (chat lanes: dedicated WARP slot + opencode server each) ([b467b02](https://github.com/lippeziny/cl0udly-mobile/commit/b467b025eb69d31f430ccb133e8d3ec2f3125a8e))

## [0.0.18](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.17...v0.0.18) (2026-12-28)


### Features

* **egress:** helpers on a separate exit IP (second WARP slot + lane_agents) ([084b32d](https://github.com/lippeziny/cl0udly-mobile/commit/084b32dee783c90a3ba3fbade23b86da5e2effe3))

## [0.0.17](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.16...v0.0.17) (2026-12-28)


### Features

* sync upstream v0.0.5 beta-1 fixes without dropping fork changes ([8e42268](https://github.com/lippeziny/cl0udly-mobile/commit/8e4226859246f6680f93bf8ecd40c700ffd9b56c))

## [0.0.16](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.15...v0.0.16) (2026-12-28)


### Features

* **remote:** optional Tailscale node for Share this phone via auth key or API token ([f69f8ab](https://github.com/lippeziny/cl0udly-mobile/commit/f69f8ab0bf4e75406aaa50f97a5715c2f306f1b0))
* **remote:** shared chats, handoff, memory sync, distributed agents, auto log doctor; finish Tailscale ([629e094](https://github.com/lippeziny/cl0udly-mobile/commit/629e0940a2cc2f795c8d54b6ff31fa61aac8be76))


### Bug Fixes

* **remote:** named args for codename sheets ([008c50a](https://github.com/lippeziny/cl0udly-mobile/commit/008c50a9828440157d9c0843c5f79cbf9af1682e))

## [0.0.15](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.14...v0.0.15) (2026-12-28)


### Bug Fixes

* **egress:** call EgressLimit.loadFromPrefs without shadowed app receiver ([41733ca](https://github.com/lippeziny/cl0udly-mobile/commit/41733cac4f91c44eed9bd548b218bf4ffaa7a8d7))
* **egress:** compile ring and limit tracker, persist timer, key burns and same-IP check on /64 ([fc4cb59](https://github.com/lippeziny/cl0udly-mobile/commit/fc4cb5947c74b5ce29f14c8c5920588395f00ab5))

## [0.0.14](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.13...v0.0.14) (2026-12-27)


### Features

* add egress limit consumption ring and remove WARP popups ([d6054a6](https://github.com/lippeziny/cl0udly-mobile/commit/d6054a610adef5453910422437abf6d5b1e6cf09))

## [0.0.13](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.12...v0.0.13) (2026-12-27)


### Features

* **egress:** keep the verified WARP exit across app restarts ([34845b2](https://github.com/lippeziny/cl0udly-mobile/commit/34845b2a354914a720331b639524e347a1c5f642))
* **egress:** keep the verified WARP exit across app restarts ([f3fb2bf](https://github.com/lippeziny/cl0udly-mobile/commit/f3fb2bf0f90bf6f733a411473c9581e97b3f1d23))

## [0.0.12](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.11...v0.0.12) (2026-12-27)


### Bug Fixes

* **egress:** dedicated engine ports and real IP swap ([18b2812](https://github.com/lippeziny/cl0udly-mobile/commit/18b2812a95d48588041fa987492563f51ce233e7))
* **egress:** use dedicated engine ports, accept same-/64 IP changes, stop server on manual swap ([a53caa8](https://github.com/lippeziny/cl0udly-mobile/commit/a53caa88b6bd7030e48260d1078d04cfe4b131a8))

## [0.0.11](https://github.com/lippeziny/cl0udly-mobile/compare/v0.0.10...v0.0.11) (2026-12-27)


### Features

* **egress:** run the Mobile TK mtk-ipboost rotation engine ([3b5d952](https://github.com/lippeziny/cl0udly-mobile/commit/3b5d9523a6931d3c0a4fbdd38dac14c98754f1e7))
* **egress:** run the Mobile TK mtk-ipboost WARP/Tor/proxy engine inside a persistent proot holder ([94b5f1d](https://github.com/lippeziny/cl0udly-mobile/commit/94b5f1d34c58233e5975af26dacee1e3ace46e4f))


### Bug Fixes

* **egress:** avoid Process.pid for Android API compatibility ([a6e34c2](https://github.com/lippeziny/cl0udly-mobile/commit/a6e34c2bded2881699ad5ebb17ad3cdeed8d0c11))


### Build System

* raise Gradle heap for APK packaging with bundled WARP binaries ([5408096](https://github.com/lippeziny/cl0udly-mobile/commit/5408096dce17818f1a03f13494e25612a89cda75))

## [0.0.10](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/compare/v0.0.9...v0.0.10) (2026-12-27)


### Features

* **egress:** live IP rotation status, clean-IP probe before retry ([e1af1d3](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/e1af1d35615be06c655ae778a1c9e116a256d488))
* **remote:** share this phone and send tasks to paired phones ([2572484](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/2572484322f811fded0523e5476d95f1136c61e9))


### Bug Fixes

* compile errors in egress live UI ([bc6f2b6](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/bc6f2b6978155bdd952b6b1ed2c8904ed0df2815))
* **egress:** run WARP without proot seccomp, verify gateway TLS and bypass local IPs in the proxy front ([ec5dc4e](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/ec5dc4e137efa22b4581004909a6d8389a7385bb))
* **remote:** expose ShareTask type for taskJson ([e33756d](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/e33756d41c24b46eab11b151dc47513637a28593))

## [0.0.9](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/compare/v0.0.8...v0.0.9) (2026-12-27)


### Bug Fixes

* **server:** keep the server alive in background and stop false restarts ([8f78f66](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/8f78f66d221e612bf5b2a7263c7de84fe3df446f))

## [0.0.8](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/compare/v0.0.7...v0.0.8) (2026-12-27)


### Features

* auto WARP rotation with all limited chats resuming, plus scheduled tasks ([4097d7a](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/4097d7a2fb19dc23ddfe7748e0c08821cb529ae2))

## [0.0.7](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/compare/v0.0.6...v0.0.7) (2026-12-27)


### Bug Fixes

* **agents:** show directory agents like Jailbreak in the picker ([9785743](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/9785743a6679cdd8c67a890c010e1d5c52a4ee14))

## [0.0.6](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/compare/v0.0.5...v0.0.6) (2026-12-27)


### Features

* **composer:** Enter sends on physical keyboard by default ([a1315a8](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/a1315a8e84ffda7351bf11e56f9196df52c44cec))


### Bug Fixes

* **chess:** fit the board on screen in landscape ([ce58c1c](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/ce58c1cb1e5917b44bb45baff26f2a8d37a03f15))
* **chess:** keep result page buttons on screen in landscape ([0c2b7b8](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/0c2b7b83d11390f96a747e263c52c1303b760dc5))
* **chess:** size the board from the rows' full height ([7008933](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/70089333c08014836415e3bf820a4c76ff1c9ffe))
* **ui:** keep screen visible beside side list on wide windows ([a9959e3](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/a9959e3d61133df2a413152b9128b6e22319ce8f))


### Continuous Integration

* **android:** build signed APK and publish to GitHub Releases ([eae1ff5](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/eae1ff5a18508088b1223710a2013ad748b33638))
* cut releases with release-please like web-video-castor ([ef8bf0d](https://github.com/lippeziny/cl0udly-mobile-fix-opencode-key/commit/ef8bf0d1ae11b38da4977348ed662c2ac5f06aaf))

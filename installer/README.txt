Javy for Linux
==============

Jav, a local-first voice assistant, built on your own PC.

  ./install.sh        install, or update an installed Javy (updates rebuild only what changed; nothing new = seconds)
  ./uninstall.sh      remove it (your settings stay; --purge removes them too)

install.sh:
  - looks at your PC (CPU, memory, GPU) and distro (Debian / Ubuntu, Arch, Fedora, openSUSE and their relatives)
  - installs the build tools with your package manager (it asks first; sudo only for that)
  - downloads the Jav module repos, llama.cpp, whisper.cpp and the models (~2-3.5 GB)
  - compiles Javy for this PC: Vulkan on the GPU when there is one, else the CPU
  - installs it for you alone: ~/.local/share/javy, Javy in your app menu, `javy` in ~/.local/bin

Options: --yes, --model 2b|4b, --cpu, --no-browser, --no-deps (see ./install.sh --help).
Needs an x86_64 PC. Nothing you say is recorded: audio stays in memory on this PC.

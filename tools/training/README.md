# Training

This program made `src/main/resources/data/projectnemesis/brain/instinct.bin`, the network Nemesis starts with. It is not part of
the mod and not needed to build it.

```bash
pip install scipy-openblas32
tools/training/train.sh 2
```

| File | Purpose |
|---|---|
| `Pretrain` | plays 640 fights at the same time and improves the whole network with proximal policy optimization |
| `Copycat` | teaches the region of the average human to predict players from what can be seen of them |
| `Export` | packs the result with a checksum |
| `NativeKernel`, `kernel.c` | the same matrix products as in the mod, but with OpenBLAS |

Once a minute it prints how many of the fights he has won and lost against scripted humans, himself, mobs and bosses. To finish early,
create the file `run-training/run/finish`. Then it still winds down for 25 minutes with smaller steps, which makes the result steadier.

If the senses change (`Senses.SIZE`), the network has to be trained again. A unit test notices when both do not fit together.

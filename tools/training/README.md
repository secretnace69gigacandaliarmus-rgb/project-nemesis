# Training

This program made `src/main/resources/data/projectnemesis/brain/instinct.bin`, the network Nemesis starts with. It is not part of
the mod and not needed to build it.

```bash
pip install scipy-openblas32
tools/training/train.sh 2
```

| File | Purpose |
|---|---|
| `Pretrain` | plays about 750 fights at the same time and improves the whole network with proximal policy optimization |
| `Copycat` | teaches the region of the average human to predict players from what can be seen of them |
| `Exam` | lets a brain fight in every kind of fight, or two brains against each other, and counts |
| `Export` | packs the result with a checksum |
| `Brain` | the network while it is trained |
| `NativeKernel`, `kernel.c` | the same matrix products as in the mod, but with OpenBLAS |

Six kinds of fights are trained together, because they share the cortex: duels, team battles, duels with guns, battles with guns, one
against mobs, and up to four of them together against mobs and bosses. Every two minutes it prints how many of them he has won and
lost. Against himself about half of them is all he can get.

To finish early, create the file `run-training/run/finish`. Then it still winds down for half an hour with smaller steps, which makes
the result steadier.

If the senses change (`Senses.SIZE`) or he gets new moves, the network has to be trained again. A unit test notices when both do not fit
together. The network of version 1.1 did not start from nothing: it began as an enlarged copy of the smaller one of version 1.0, which
had already been trained for more than two hours.

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 9.1 | open ok 8193 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 10463.7 | play ok 10462963 0 steps failed, 6 bodies · status=1 body · 12,800 mm² · 96,000 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |
| 3 | Finish the shape | fail | 6.0 | clay fail 5635 java.lang.OutOfMemoryError: Failed to allocate a 24330256 byte allocation with 6514480 free bytes and 6361KB until OOM, target footprint 603979776, growth limit 603979776 · status=1 body · 12,800 mm² · 96,000 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |
| 4 | Save | fail | 11.1 | save fail 10369 0 bytes · status=1 body · 12,800 mm² · 96,000 mm³ · toast=Save failed: OutOfMemoryError thrown while trying to throw an exception; no stack trace available · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |

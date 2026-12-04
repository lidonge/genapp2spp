# IBM CICS GENAPP inventory

Source revision `f6f3f4b2580d31b7d8dcc31ce3e3676f4cceaaaa`. Counts use tracked blobs and physical lines. The EXEC columns count fixed-form noncomment COBOL statements, including embedded SQL declarations.

| Group | Files | Physical lines | EXEC CICS | EXEC SQL |
| --- | ---: | ---: | ---: | ---: |
| BMS | 1 | 688 | 0 | 0 |
| COBOL Db2 | 8 | 3,425 | 95 | 56 |
| COBOL VSAM | 7 | 1,162 | 65 | 0 |
| COBOL business | 7 | 1,212 | 64 | 0 |
| COBOL front end | 5 | 1,582 | 126 | 0 |
| COBOL support | 4 | 1,601 | 150 | 0 |
| Copybook | 13 | 417 | 0 | 0 |
| JCL | 29 | 3,514 | 0 | 0 |

## Db2 DDL

- 8 tables in `base/cntl/db2cre.jcl` · `customer`, `customer_secure`, `policy`, `endowment`, `house`, `motor`, `Commercial`, `Claim`
- 9 indexes in `base/cntl/db2cre.jcl` · `iCustomer`, `iCustomer_secure`, `iPolicy`, `iPolicy2`, `iEndowment`, `iHouse`, `iMotor`, `iCommercial`, `iClaim`
- 8 tablespaces in `base/cntl/db2cre.jcl` · `GENATS00`, `GENATS01`, `GENATS02`, `GENATS03`, `GENATS04`, `GENATS05`, `GENATS06`, `GENATS07`
- `base/cntl/db2del.jcl` removes the Db2 objects. `base/cntl/db2bind.jcl` binds packages and plan.

## Tracked files

| Path | Group | Physical lines | EXEC CICS | EXEC SQL |
| --- | --- | ---: | ---: | ---: |
| `base/cntl/adef121.jcl` | JCL | 74 | 0 | 0 |
| `base/cntl/asmmap.jcl` | JCL | 66 | 0 | 0 |
| `base/cntl/cdef121.jcl` | JCL | 158 | 0 | 0 |
| `base/cntl/cdef122.jcl` | JCL | 244 | 0 | 0 |
| `base/cntl/cdef123.jcl` | JCL | 284 | 0 | 0 |
| `base/cntl/cdef124.jcl` | JCL | 31 | 0 | 0 |
| `base/cntl/cdef125.jcl` | JCL | 34 | 0 | 0 |
| `base/cntl/cobol.jcl` | JCL | 114 | 0 | 0 |
| `base/cntl/cpsmde2.jcl` | JCL | 203 | 0 | 0 |
| `base/cntl/db2bind.jcl` | JCL | 148 | 0 | 0 |
| `base/cntl/db2cre.jcl` | JCL | 1249 | 0 | 0 |
| `base/cntl/db2del.jcl` | JCL | 45 | 0 | 0 |
| `base/cntl/defdrep.jcl` | JCL | 52 | 0 | 0 |
| `base/cntl/defwrep.jcl` | JCL | 41 | 0 | 0 |
| `base/cntl/itpentr.jcl` | JCL | 15 | 0 | 0 |
| `base/cntl/itpll.jcl` | JCL | 18 | 0 | 0 |
| `base/cntl/itpstl.jcl` | JCL | 39 | 0 | 0 |
| `base/cntl/sampcma.jcl` | JCL | 81 | 0 | 0 |
| `base/cntl/sampncs.jcl` | JCL | 11 | 0 | 0 |
| `base/cntl/samptsq.jcl` | JCL | 13 | 0 | 0 |
| `base/cntl/sampwui.jcl` | JCL | 114 | 0 | 0 |
| `base/cntl/wsaac01.jcl` | JCL | 32 | 0 | 0 |
| `base/cntl/wsaap01.jcl` | JCL | 99 | 0 | 0 |
| `base/cntl/wsaic01.jcl` | JCL | 32 | 0 | 0 |
| `base/cntl/wsaip01.jcl` | JCL | 122 | 0 | 0 |
| `base/cntl/wsauc01.jcl` | JCL | 32 | 0 | 0 |
| `base/cntl/wsaup01.jcl` | JCL | 99 | 0 | 0 |
| `base/cntl/wsavc01.jcl` | JCL | 32 | 0 | 0 |
| `base/cntl/wsavp01.jcl` | JCL | 32 | 0 | 0 |
| `base/src/lgacdb01.cbl` | COBOL Db2 | 328 | 13 | 5 |
| `base/src/lgacdb02.cbl` | COBOL Db2 | 225 | 9 | 2 |
| `base/src/lgacus01.cbl` | COBOL business | 179 | 9 | 0 |
| `base/src/lgacvs01.cbl` | COBOL VSAM | 121 | 8 | 0 |
| `base/src/lgapdb01.cbl` | COBOL Db2 | 595 | 20 | 11 |
| `base/src/lgapol01.cbl` | COBOL business | 169 | 9 | 0 |
| `base/src/lgapvs01.cbl` | COBOL VSAM | 188 | 7 | 0 |
| `base/src/lgastat1.cbl` | COBOL support | 140 | 9 | 0 |
| `base/src/lgcmarea.cpy` | Copybook | 103 | 0 | 0 |
| `base/src/lgdpdb01.cbl` | COBOL Db2 | 245 | 10 | 3 |
| `base/src/lgdpol01.cbl` | COBOL business | 186 | 10 | 0 |
| `base/src/lgdpvs01.cbl` | COBOL VSAM | 132 | 7 | 0 |
| `base/src/lgicdb01.cbl` | COBOL Db2 | 245 | 9 | 3 |
| `base/src/lgicus01.cbl` | COBOL business | 166 | 9 | 0 |
| `base/src/lgicvs01.cbl` | COBOL VSAM | 230 | 14 | 0 |
| `base/src/lgipdb01.cbl` | COBOL Db2 | 1030 | 12 | 16 |
| `base/src/lgipol01.cbl` | COBOL business | 139 | 8 | 0 |
| `base/src/lgipvs01.cbl` | COBOL VSAM | 149 | 7 | 0 |
| `base/src/lgpolicy.cpy` | Copybook | 107 | 0 | 0 |
| `base/src/lgsetup.cbl` | COBOL support | 533 | 84 | 0 |
| `base/src/lgstsq.cbl` | COBOL support | 126 | 7 | 0 |
| `base/src/lgtestc1.cbl` | COBOL front end | 347 | 30 | 0 |
| `base/src/lgtestp1.cbl` | COBOL front end | 318 | 26 | 0 |
| `base/src/lgtestp2.cbl` | COBOL front end | 300 | 25 | 0 |
| `base/src/lgtestp3.cbl` | COBOL front end | 299 | 25 | 0 |
| `base/src/lgtestp4.cbl` | COBOL front end | 318 | 20 | 0 |
| `base/src/lgucdb01.cbl` | COBOL Db2 | 222 | 8 | 4 |
| `base/src/lgucus01.cbl` | COBOL business | 172 | 8 | 0 |
| `base/src/lgucvs01.cbl` | COBOL VSAM | 136 | 11 | 0 |
| `base/src/lgupdb01.cbl` | COBOL Db2 | 535 | 14 | 12 |
| `base/src/lgupol01.cbl` | COBOL business | 201 | 11 | 0 |
| `base/src/lgupvs01.cbl` | COBOL VSAM | 206 | 11 | 0 |
| `base/src/lgwebst5.cbl` | COBOL support | 802 | 50 | 0 |
| `base/src/polloo2.cpy` | Copybook | 11 | 0 | 0 |
| `base/src/pollook.cpy` | Copybook | 9 | 0 | 0 |
| `base/src/soaic01.cpy` | Copybook | 22 | 0 | 0 |
| `base/src/soaipb1.cpy` | Copybook | 34 | 0 | 0 |
| `base/src/soaipe1.cpy` | Copybook | 26 | 0 | 0 |
| `base/src/soaiph1.cpy` | Copybook | 25 | 0 | 0 |
| `base/src/soaipm1.cpy` | Copybook | 28 | 0 | 0 |
| `base/src/soavcii.cpy` | Copybook | 8 | 0 | 0 |
| `base/src/soavcio.cpy` | Copybook | 9 | 0 | 0 |
| `base/src/soavpii.cpy` | Copybook | 16 | 0 | 0 |
| `base/src/soavpio.cpy` | Copybook | 19 | 0 | 0 |
| `base/src/ssmap.bms` | BMS | 688 | 0 | 0 |

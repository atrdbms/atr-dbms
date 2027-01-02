/**
 * ATR-DBMS app – employee live record.
 * Receives records from the ATR-DBMS Android app and writes them to the
 * "employee_liverecord" Google Sheet:
 *   Sheet1 : Name | Designation | Date | Time | Longitude | Latitude | Accuracy (m) | Device ID
 *   Staff  : Name | Designation | Registered on | Last seen | Last latitude | Last longitude | Device ID |
 *            Place of working | Division | Range | Section | Beat | Employee ID No
 *            Tracking | Area
 *            (place columns are added by the script; chosen in the app from the Employee Database)
 *
 * Only inside the forest (user, 2027-01-02): a location outside the compartment boundaries is never written. The Staff tab
 * then says "Outside forest area" in "Area" and its last position is emptied. This holds for every app version; newer ones
 * compare on the phone and send no position at all from outside (ForestArea.java, the same outline and the same rule).
 *
 * Admin, the Field Director, District Forest Officers (DFO) and Forest Divisional Officers (FDO) are exempt: nothing is written for them.
 *
 * Retired (and deceased) officers: nothing is written from the day of "Retirement from Service" or "Death" in the Employee Database, and "Tracking"
 * in the Staff tab says "Stopped", so that the Live Tracker leaves them out. The reason is not written: this sheet is open.
 * The Employee Database is read every LEFT_MINUTES minutes, so the account that deploys must be able to read it.
 *
 * With KEEP_DAYS above 0 only that many days of Sheet1 are kept: the first record received each day also deletes
 * the older entries. 0 = all records stay. The Staff tab (one row per person) is never cleaned.
 *
 * Setup (once): open the sheet → Extensions → Apps Script → paste this file → Deploy →
 * New deployment → Web app → Execute as: Me, Who has access: Anyone → Deploy → copy the /exec URL.
 */
var SHEET_ID = '1Tuu20MIC279drwWkGVW9ECoIPZTGixJMeKCjUt0Femk';
var TZ = 'Asia/Kolkata';
var KEEP_DAYS = 0;    // 0 = nothing is deleted by itself (user, 2027-01-03)
var EMPLOYEE_SHEET_ID = '1tHgRWp41yk4ECGzmKRO0wG-FlKAvsSBQ5JXAGfz8a5A';
var LEFT_SERVICE = ['Retirement from Service', 'Death'];   // the words of the Employee Database site (index.html)
var LEFT_MINUTES = 10;
var OUTSIDE = 'Outside forest area', INSIDE = 'In forest area';
// Outline of all compartments together, written by android/tools/forest_area.py. Do not edit by hand.
var FOREST = "e}sdBg~gcNe@uOqRaO}D`A{EE^rVeId@e@wW{BgI}T}YqDw@oF`BcQn@iQ}@cRcDaBiHgiAye@_vAkh@wKwMrF{Kh@qe@iA{`@yAcG{@kPDwQr@sEyBcIP_OjPiE`@gVfAeA|R{K~LfGz@l\\cB`}@|VjZjIiAbGuXhF{r@zDeUXmK~EwLvB{N|AuBhJsEh@qDxAeAbPrBjBm@_@uNfCyCxCCpIhFvNtVtC~AvAoUlBoF|Beb@xKwRbBsI@cJnAw@dGrAp_@f\\xRmCbWi[nBm^tc@qUhSf]r@fY_AlFtSvWjLdkAeHnHmHlw@FtMbFng@zG~@tIbRuFhTsEzFmj@|EaB`ZrGrDbBrGUfm@nAv@hBnPsFfw@uEjUe\\hCsCvEuClK~ArKsDl@\n{podB}uocNgAud@~Naa@ySy|@vOuChTbHaD`mAk@pKiHtWgNxL\n_ardB}zubN_x@kPch@yG}MwHuEqf@cd@gy@eEcQeLmQ|HeQ|J{q@fI_\\nAue@gB}@mAd@}AnCq@vFo]wLoWb`@zCd^kFrFmL}Od@}G_Kai@iL_IkCii@|Egn@rAVbFp]`YvDThW`XfAn^wTlFkf@zFh@r@q@|Ac_@e[KHyBbHmK[cKqGaO}[oj@}Wa}@z@mb@vBgG`Nh@bTlc@bADzCoD`CVrEnp@hL{C~T}OlBz@|DxGxBvQO~Z~fAvr@pOsEtHg@]|MmPnWcZjGDtJkFhJyItJ{JjDUdLnFdQbX|@rQjSpIg@pAu@jCcShEb@zHu@fG{IvD]p@kFlEyAjBmD~Ce@n@yDlFaBj@wCfGHhHiZrIpC`GZ|UeD~IoPdJbC~BnCfE_EjKe@vG{F}NyOjMoONgHxEqCtWc[wTiMqU_JkZkShJyNd@aCqa@}QiK}RdKqXdS?j\\{y@pGcTfC{Oje@oVhFEjMwGFmQvqA|V[hOnAp`@fb@|g@x_@d@Fxs@eGh[nIvd@xCpBlOo@bDlXvL~[_S?oAdVgCnCuPgByCxAsEbNzEtK[tDoD`DmHvB_CbFcIhIuGdC}JvJqEUuAn@oAjJaDSuCsO}@RoGxM}EnAwEuAA_GiBg@kJbH{AtFgEzDqPhMcIA{CrGkDiDiGdDyDeB_LWkFx@_DlHqAnHaEfCc@vFyCpAq@tFzLpe@nDxTfMfd@{@jK}@~ByCnAoDgBuBjAqEwB{Dp@sAbCrAvIoI`UcRjMy@tDz@~EuIfHcHMmCoB|@uWeHZV_D}@o@_HvDgCcAuCj@NmBtIqO{AiBeDFQiGqENpAkFy@cBoFzD}GM_I|Bi@cEyDc@i@rC}B~@sBu@mBzAg@lAj@bCcDdADtEz@fBvDEx@z@_@xDsCl@mBc@SaIgHeCaDbBJzAfBD{BlBeCRqA`GwDn@o@{DoAi@qBdIsC_C}Lb@cCq@kCaDtDoAdAcBw@_EyGy@sBfBJtCiAIqPkIx@wGaAgAsBdAmBSqAtHeMW{DfFoFtCZxByAJw@jB\\hEhRtIxD|K~FuAbBhCnCLzHnE~CjCb@vF`FfDDdCqHnHaJgCmDcDiE~D@pApBfATvEhAnA}CfCO`FcDpHjCvCjEy@p@zAjAJ|NyIvGnDXeB_A_F`AsClB{BxGAxAqC[eBdImGfDzAdBxExDl@V}@sAgDzEsDYmC`HoFhDxBzAMb@cFpD{FeAgBmCc@|I_FtB_DRnCaDnGnDtBqFvJnAjD`ClAtClFvC~@pBm@}@_C^eAjJgAxBZNdCxAdBeBbC{FnBfDpG{FdHOhHaBrBgNnDwAjJnFbAqGxMeWrAOhO\n}{hdBcofbNeFuDsPfAaFyAcB|@wPcI_Rah@nBw@QmCwE[tDyPaJJc@aH}IbAyKwDrA}SqFaIiSeFsL`EcD_AqIrG}Xh@cMsH_GcWeFaAkGsFoJHyNbCqLuBsXaBiD{F{BaJX_N`FaOaDuSoA_VbSuBlZxB~NsOvRrKjEbFzCpTSz_@~CrK~H~GxDxB`LC`HgKnEa@vMjA~LlF~Cc@pDgQYohAuEcE`FcGs@cEtA_K`KiTfAeHo@u@yAb@BoGkD}MbBmJ_F{MjAcIqGwHoC{Qo@oQvA{MrAeCCwElBiEcCkF}EgBuC_FzCaDlFQpA}AKqAgBgA_AkIqGoJ}@aEt@aF~EeCcGqFiB_L}H_H[eDdBeCbEmB|HFhAs@pD_YxAuAjFs@C}DjDyAlB{PbFyErD`@jEpEnAM~@cB`AVhLjKtChIpBhBxAk@hBwInB|DnDAlEuBtE{EXyBt@AtBtBiApOh@x@|ACnJeGtD{MlBKdAqBaA|J{E|GdHlOiD|K@vDsBdAAhBr@hAbBK`DwGxKyHh@gBlBp@^zErCvGwBxEvBbEoGpB}@bDlBpA|JkBn@bMdBjAcDpJ}HfDYvMtBEbAoH|BBfBlAnAqAjB|@jA{@|BwMzGoQLgC{D_LAyE`As@zBpGInHv@|C|CfEzDjAnBbFHxNiGvNlEpEl@bI~I~LzCvQ~BnBaC~BCnD~A^|CzEhHRbGgFxC}HaApGBzHdJjKTlG|CjGKxAyC?wDfB}BoBkNsDkDxEuGVyAtD}B`B}H|BuGmAuGaIiGAyEtHmDlA_IEaBfC{Bj@c@jEx@lBVvKlAz@tCYpAp@jJxZChGiG~PDvJnKxKhCvGwApLzDfEQhD|E|BvCBbE|GKfIcFzDwBdE_I_DcJnAB|AtEr@bCnDOtC}DxEJhA|AFhI_FjEfCjFk@fD|@`GiEbF[fCsC|@gJhB}CNkI|AaB|AkHv@iZtAiD|@}IxAc@pC~AlAxFlJnFhBlDRpOpDjMLtG_B~AqC~Kd@xLcA~I`HdHtGxDrAcBdCY|BcGnEyDpEeB~HH`FqChCqGrKyEzAoDdGy@cChGmAjMvApO|CpAvCdI~DzAdFjIhEFjBnGz@ZtC_EtCcJGwBvIcJbDc]zCuCdFa@BpKfChFg@vErBvBbCxTYxLz@|CJzJfFrI`DzAhC|DnCt@iBhCSzDsAr@iLYyDvBsF^iFvGaBrImGtEoGi@_FuC}FqIgC?qDlDeFy@wBzC?vEyClAcAnCnQzKd@jKqErAmH}@qEnB{LaAeD_CkDsH{DgCwM{AcAsBz@yEaCgAiC@oAhGoHpBsC|C_EGaGvB{E[yJzBcCk@yDqFiA}OrDqEzQyEAcAeG_HkI{BgV{O_G|QqCjDmEZcOaR}DMwBpPyBrEuD~@yBeBsAFq@~C\\~BuEz@mArDzBbUsCbHiCvAa@tCzFlL|Cb@Q|CgA~@cAs@mC`AwEtEq@jE\nipbaB{{x|MeDwBgD_GuJrC}L}[jM_ZdB_WtNoj@gMyE{@PmEvIlChMW~DuIvSyGdI_D`A}G}JeDmJN}CvCiCzAAjBwDeBkMqLiS|Eq`@yFeAsGTaEtWiDMw@}VcFeEiAf@_AxQiIErHqsA~AmLvBiEzK^Sd]p@f@bEk@xLcd@NqXmFkAyFT}DhU}Cd@oBiEa@iJlBkJOax@uJ_@kGyLgVKwTwOcQgRuFeBuCgEyDuT}K}_@tR{q@vSsQuGaFC__@gHqAqJxAiAcDuEt@fA`FYvKm@`DqFpFfCxCaA|CpF|DqJbc@_DrEs[dLlGqd@j@cOkFoFiKaXwS{^}@M_JnEaKzWgGOM_ExB_AzBoNV}MjCuWcPg^cJ]yBt@{AzC{UrIhCrR`@xLmBpf@ZtGnAzCeBtA}E`CiCFaB}j@VyMdBiNsOuC`A}Sm@w@eCrAaD|GgAdF?nKuLnU?hE~DbIcEl@qFfKuIOcEfHqEcCr@a^|DyHSwB`D}A|Tid@gBuBsHa@iTrWiIdWaDdDcKh`@_W}Hn@{CrLiIzGkKdKaXhOsQtFcNm@oHwGqEuCg@}VA_k@sF{N_EkIAkGoJjG}SxK`@bRiFZaC~KcBz@aHrFsKbJxBpUpPtHxCxKh@fJuA`DmBfECtHwCpZg]zCe@vIaFe@aFdH}EnCoKD{i@qNw}@ma@hDiS}Iq_@cU{OwDcQ{@eH_CaOrE{E|Dmd@~KoCrDse@`Aal@gP_B^o@tIdBdIMdSiH|NkF~P`@dAkGl`@fMdKxV`C|GpBLpZtNvAfFnGP`PcLfCaHnU`MxFXtj@tMh@oEtGaKfC{T`B_MuCcDhHtDhMeDvP}@xYwEwDaEc@sMdCuL{GaZjf@gEfCol@y@}S{F}ChFeHjDcBvJWnPuCxMaLlE}DdNmEQkO{GsGBmR_E_@}K_AyBgEmAwFnBwBcCeGmBcHsKsCLcIbLwFxDoD`@cF_GwEaC{Ff@aDoAoe@kCeUp@_JgBkFaDoHU}t@dnA_IjScFaKiAK_Qzc@we@oW}SHoMwIzEgRfH}GpOyXlA{EFuL|GiUcFe\\}NgAqImH_TiWtHOhIwFpJgQj@iHx\\qG|Q}QfGgKvFaRnBaKbBeWvLw@pT`DjGaApNoHzQgXlSa@~IyAdFn@fC}BnJM|VuCvP\\z]wB{DrMeLj`Ab[qAzMl@~XnF~DvC|\\\\~BqA`YrGt@iDrJ^p@e@vVosBo@u@}c@UmEmLyHOi@iKedAg_@tDuSxXmgAoBg@yE~AuL`JeY~FoG`@qH}GcOcYyBiVf@gHpAiBzDkA~NqAfKjHnE]hDyD`BuFo@kGuIsLiKwFoLqBqCiCuJcQ_Ha_@j@qd@kBeOiEmC_[fFmFHwL{BjCmT~IcL`E_K|T{EdJeE~HoHAiNwAkCgD{AuNm\\xOfHnl@hNrD{t@_@qQ`Pi[j\\fNvZ{YpCsEtTgkBzXeuCkBgm@gBcPm]YmFuHmWqA{B|A_KaGcMiAsCqDyEH}CiDcABo@jW|CvKlEpJxDvNhMvFbErP}AfO}D`LoKzKeCdFA`GaWlGmCMqGsCoQoL}HtBJzFuEVu]\\yPoE{FSwf@`Sie@iSi@eToEcQ{AIaClBmd@cYcLwMuILgMnB{AlLXhNrJ~Lx@vCa@~DwG`AsNoGa@rA`DhC`B~Ee@hGyFpAcP}EwABe@bALlB~BvD`U|EpGrIH`GwFjIyKfIgF`B{DI{IsFaDiHmMkJwA{IiDiH}HyYCuDwJaJkAoDsXoGcQoJuQ_EiAuHhBqFf@yImQ{b@f^{h@tlAmTeAyp@sBe@qjBrAer@}_@Ayy@dTaR~g@_\\pNcLpBe_AfP{U|D}Br\\aErIoCvP_z@vTkh@{D_H}TmSuMeHiEq@}H~A{CK{G_E_OrIoT|CcIpKuZq[ya@eLyd@iXiVfDaUhPqB_@qK_MeSaHgZv_@wWl@sKuIkDc@wGvBeHbF{S]o[dFm`AolAkOsZ}G}A{FdAsTwBwMa{AmLef@o@iIgz@w]ssA}zBnL}IsFuyAohAgpAa\\u[mD{IkEeTg_@scAkd@eYeQ_HmQyDcI_Fe~@yt@ql@{`@ejAw|@s_BaVcWsMkbBdKyKdTpC`u@cT|VuO`f@}YnGaFByBnBtCtD{a@bPaZsIeUq@qF`K|DjGrBVvGoBdDdBdAjHW|C]pA{CfAgX|C_NR}KqFcQ_F}YeWdAgFnDcGxPcI~FuU@aLvAoE~B}BrKqDpLmIbFiHzGoFtFaMwC{UIqNpQaa@yFeO}GVqC}CwDaW{FwIsToMaF{E_FwL_AeMjE{DjCcGfGmEnE_LsFeYEyZXoBtBq@dDoG`@wN`HObB{AfD_ZtPmNhBgFo@yUqEc@SoA?sEdEcEpA}Gc@ui@jGqGtMcU^kOzBaP~[iCxOqCf@{@yHy`@oFgGq@cGdBcJoBeIjAmIk@}QrIwGHqc@bAyJu[_~@fAqPq@sBoRcOm`@kGiA_IrTkb@lNuPZ{A{ByM^aDhAkB~N{EfB}B?eG_BuCeMmGbUi[|LgCpb@r@j@hAkJrIuCfA`CfCfGbA{CnFsGtDAvEz@`@dZmD|@|PfDhAVtAlFvCzGmB~Kwf@jL}AzE_CvVfLjDuEwDsHoVeEoSuVkOoJS}R|I{RlRjO`EGbBeBsE_OKoJ`UmBbCkIcc@uT`FaJoByIfJyBc@{AsCFaFyMuA}GP_VvQq\\xPyA|Ct@jFrFbCyA@cA{PyXfEoHwCyKnHcEpH{UdJxEhEwEoAeGoEoAG{DyQoJ_BiDdQ}O[}CqNk@HwGgM}PdXsd@fGaOvT`R~g@iXvIzMgSxKxG`b@pArWbK_@PwJ`BYpFZxHvHbRWzBlHdNcEl@}G|HMlAzC`Eo@KgQ`CaK`Icn@dDiFyM{a@|CaTaFmOkGqBeHwc@qAmBqR_Eu@sRhD_X`OaH~MyBtWwA|N~BlHDx@kCIkDaH{JYuGgF{OVaEfD{GCeHxIkFvJcNtKoH\\qGpAmDdJqFfUyC~NrD|DwNfJeM@qC_P`@qH{FcQwEyFyJjAwNvIqU`YqZte@kXdAeNlKaL~QyW|FqDbCga@rBaEdDoCqAuAoI_A_DwZv@ca@jBkHpLmKgAs@sJnE{GlMCrT}DfMzGvQf@zF{AbJmGhJdE~Jd@vDm@dGgUj[kUdT}RpIgQlMgNxGyI`IgL|G}RzQd@tApI}@gHxQW|WwBjPgBtEaItPeMnPkg@de@sNnQiGtMw_@xxAgHpLiYpWoLvPyHtQ{FdZcG|KmzAqYaU|L{RhH|@nZ|R_@~_@lJaTr_@cTp_AmTLmCp`@j@~CnB|BpQdAIfIuU~A\\bGqAvLaGrP_J`HdEjPcM~GcGYuv@iN}Mrf@wg@lJiWnp@a[x`@ya@jEvEzIxV~X_DtJXtG|BhCTjB}@dOi^fs@rHxFgS|nAsEnDiYGkViB{HbCoHvIeA~M`Bf\\lCdK`Cpg@|AxF_EpG_E~BlAfSaGvFgBlJnDza@yGzd@oRuDiFj@`Dg`@eUaGcBsB^ah@nG}OjDse@dCcFhGu\\aAyFbAoUr@oCrD}D\\sEy@mCcJsKaM{DoUiQ\\yt@m@eGuCNcaAku@}D{OOyApJqLjEPvDnJtHaDcAaG_EuGhAySqCe[yAcFiLmGaBqVzOiSgBoI?yD~FcNhFs\\qAgB_MxCmAmFb@sErEgIkIeKeDsHgLqGzNc`BuLqIlAc\\dD{Dh@mFn^JeAkE}PyTDoCpR}PjEyFzBcGaDsUvBH|KvG^mJ~HjAbAaKb@oQsAqDwGl@a@oA_[ieBhHoEfH_e@_AiDsKhCyBgc@fD@l@yEm@u@sDVBqM~k@oQAhNcLrNzHjFuBrJbTjO|JoKxN|Frc@_Mn\\zMtX_E{BkIkFyIdBsb@aZqNoAl@sIbOaHhBqMaOe@eOsDcDyEuOcJgA{DwEWuCkMgM{LIQyGrD_Ca@qSsCcHzA{X|CoG|RXJbDpFlEjJ\\t@ac@xBwGeCuDJoFbDg@nD}L`KNKtUpDh@dCec@bB_ANiFr@m@WaRmEoQGiJmFeNwI_A{BoEIoScJgKbEmDzFx@vOiFlVTrJqBbDfDdJ?lEjN_RB_CxIpHpOpEu@cAdWtIrArEmI|EIn@tHvOdAlCfBrR~XnD_@^gGvFqQfGfD`BvI`ItEu@~NrC`Im@x]r@dM[r\\vC_@~J{Id]~AzRbKgBvo@kBzDpAdDM~GxEpLwMdToErK`FzGkC~HrEvLhDta@nHJ`Um`@~SkHnAaR~GeOoIcSnHc\\`ImZvV{Pi@wEgOmBmHpCaDsGxAcLcGuNvBoJdDgEhLcA`EqC^iFwBkA\\{D}Ec@qHrIq@oCsJeL|CiHaBgFaIMj@cFyAcDiF\\}CsLsAa@m@}BtAcIoCcDtAeGcDqCoP~BqToA_M}RKsWgFeBKcCfHmMhFxBtPkElW]cAkTrCoBtJ{@a@aKrEbBtD?l@gCvCuAoAiCmFwAmJc@W{AzRqJTgJ{G[o@_CjGiXdBeDjX`K|GeM[iAwQkEeB_CnHaMiAsD}GHkKwAuAwGuGgAgFsGsMmF_AcDvAwDfC_BfFm@tCgBlK_@s@yOzc@wQGqLwEgAyJsNuFhGmAbE{SyIyAqE_D_AAeE_Dm@M{AsCiBK}GjIRfAwAs@{BtF{Et@gCcCaFmAUeK`LgCmBTyGcA_Fn@mEwAeMDcH{EeFiECiCuCuCSqAkBkACo@zChAfJsCtEqABkEsCqBJ_D_BwNlAaC}G{Ey@oBJmBnEy@AkHyMtBkClITnEyCw@mBmDYyEoCeIiB{@yEbBwFxJyMfCoAxG{KeDgTT}IiGgPeCsMj@{Ug@yJ}DwKWuLoAiFZu_@hA{EnC_CbEOxF~DfHfWlA|QfG`_@}AlS^dKy@zCaDzBS`HnJva@zDhHXhG`B\\~@y@PoFu@}DfB}CaA}CvAiC`@{JmCuNdAwM{AmG?yZsA}T?iRhBqVlKjVtIfFtBdDlKiCbA}CGyE~@YnCzIvC`A|EbHnFvCdA|JzEd@jHm@}A|DN~AlBzAhDaCPvDgBpF`BfG[dFmAd@iMsAmBbBzArEfFz@rBrBdAbG]lEuHrM_A~GcEtDiETuAxAv@jGqF|EpAbEnBNkEtK|AjG_B|Bv@zCg@nE`B`J_AhJxCzE`QeCdFHrFjElEp@|E`F~AfErF|ChKi@rGeBlFqEfXs@~Gz@j]aClJwCHeGjGoDjLtGtJvCjN{@bFbHrCx@jAc@d@uB{DkOAkEbC}KnErDbEdLfDxBfAi@fCyHrJ{B|@iJqB{HyB_@_PlBiFyAv@kDtQiOU_EeDcFuBkAaFWuDrAmC`Dm@jF}BxCeDU{BqBZcCjDmBlCkJhC_Ur@}^oDuPr@OtDrCbAUpCmJ|IiOrBuH^eItE}Gc@_KsEwFiCgOE{BhCqFrf@{f@nYaR|GoMxEkEtBZp@xG|GvQ`DfYMlSoEtLdA^jFcDlEXbGjJt@nFfGzFHlKxEbFpEx`@SzEeCtFmIfF\\dAfDVHlCcKj^_LlRqBvGqBrTuBpHL~AnAx@vJqMzAiKvRaVhC_[bIuOnHgGhAwIGcIiAeEqGmHSaBvAmIjDcIpAu@rBf@hAlCbE{@jFv@zLK|PvBRhC_EbJn@`AjCsAdFoIjFoD|DBhGlClAqC~BwAbLlEjEGpDhAjE`HPtJeDtH{PfHuA~Jl@z@vCuB^cEtIgAlEkCbGwH|B}@vCPtEsJdGq@pCuGxI}BdL\\`Gy@|KfDh@jFo@fD}HxF}@fHsBlD`@xFvE{FzAeFzGkGlFeJvNNs@kDgEkD`CoA|\\|ChKvIt@]fAkFnA[rOr@zBfChF^hCxAvJoBdArBsArOgIzHIpCp@l@bE_GrGaAtCoFl@}FnC{FdC}AfCG`BxAi@pKl@t@`MiPrFbAbCnCdDoAtFpBjJ?bBrA~CvUlDfMrAu@i@a\\dBmDpBkAfBJbDzCxD~J`AbKlBhAcAsb@tTwGn@eAI{EbUeLnNeCzJz@~IvCn[jFOdDmMhQmEpOe@vOl@vh@wD|Lo@pJb@`JqAfD{FbGiVzQuDvG_E|b@uBhEk@vOaC`IyCjCiTdFuFxCqFlGgChHeGvE@vFoEbBTvAjEnCO|IrA|Eu@fEiEvDcKpBo[dB}IgAgHuCyBrD}F\\wIwFyDa@eGrEc@nCcBdB{TdCbEbH_CdKfH`DlBbCp@dFxDnImCjGuQlK_TtAkPhGd@lAlDZxWmCdCxAn@rBwH~KoEdRuItQtBzMvCvBdAhD_@bJmGvRp@dApDaGjFcUrAef@xEaTfJiRhRgWtAyOcIsVo@}FlAmGjD{CnK_D|MdCxRd@~f@cBnNcCvGoFzD{Jv@o_@vEiMpJiJxWuAtGsGnFeLtM_K`AcDlBcZuBmL~@kKrTwVbImPjN{RlD{VqUyi@g@{BfAuGpVqUlNkThX_JjPmK~PwYhGePnUgSzYgl@|GgKxCkAnpAjAxn@hP~a@wAvdAnCnYeA~~@|BvMpAbJpCp`@`V`NrEfIXdOiBfq@jFbVy@r`@|BzR@jn@tGd^~G|`@lRnNnLjVhc@nHnS`N|q@nJpm@|h@b~BtCl{@QbVmAhJ{GvU}Pja@eFpJebB`~B{DjXJtJtDjUxPtf@x\\t[fBhJwAhVmEhTeIbT_Tt[wCzJUnOxOle@tArKGfIaFvQab@xo@mNj^uHd[gDhV{Fp`AiJfs@`B~}AnE|ZhnAxz@jVdTfeAbu@jJpLvBlIr@xKaAnc@iEtTN|]xKrm@pa@xeA`H`^nDff@bSzo@hOp_@lTd[tIlXhCfP|E~LzSxZvLzIjOrEhJ\\rKoAt^wLtW{NvT_Jpu@aQ|c@sFdTwKhh@ef@bU}FpQs@fK\\d[~JzTnDt`A]rb@sAhPp@rE`CjHvIxFfIbJ~SbHxXhKdZlFhHxUdTfE~HdT`XlCnGpAdJaA`SyCp@aVg@gPrAkx@dOktApc@e`AhOid@xAsYpCe[lIcSdKiLvQqEfRkLp~@q@`N|@zd@rJnw@fH~ZzFrFdKzBtYW`|@}LbkAuUlVoCx[qAhl@uJn\\sBr_@k@ln@rDzZzGpo@dSzZdW~SdVhBOg@~AtG|Gjk@nWz`@`ZvOjSlRno@r\\vk@zCnCtt@vZ~UhV~ExHtSpn@dBze@xR|{@d@`XmBrZHfLjF`b@|S|a@jVb[dBv`@g`@|f@sh@~a@kKtp@}Yt~@oCnd@wn@ppBwd@dZgIfIgTdOau@`[ca@t\\ks@`q@wU|]_j@t@{a@vjAwK`b@cFn_@cAjj@s@lC|CzT[rXp@bIzItZjAfJnElJ~T~WtOpKfO|FhYlGzK|Fnb@`a@xJf[pLhLdQ|\\jXp_@zV|n@pU`^jHpSdCdOL`KsAt[iE|Rkc@z`AgI`^eElGwHvU}AnSiJpYuE`c@aJ|YgC``@}Qhu@mZzbAgClNyDzf@c@lZ_BzEoNuDsHzHqNno@cDXwFxCn@~J_A|Fr@xKkEfRlDzG\\~OwC`HsE|VmEXc@v@tE|Ni@xRb@lCzNtFuDnKrIrRbMdBlEKsAdj@cFtYUbHx@xTtF`WeHv@mDnHs@vOvCjG?vF{MbGfAvAdJbAlCfD`@lDwAtIwO~I\\lCdGpBA`DyGfIk@`KeDtN_EpJfDrC|B^dEcBVzDbA\\zIcDzHwItCaA[gKsAyGz@gK|Kc\\nEGbCnLlEtKn@~E[xEyBhIkFtGyLn@@tB~CjBhCbEt@pEeArJ_FlKqCdCiF~MkIzAuA~@A~ApMgBvHkO~HmGhIqC`BNnD|Cv@rSfBt@v@kAe@}L`AoE~J{DbMiB|HG`CbAlCrGhC`AfFF|CvBtB`EvFa@hCjCvCfFc@dMvEKdDdBzGnQdEtByAtL{F~AwA~A`A~BbEfBl@hD{BnLCvNoEnVHvGcA`EeMdJ{AlI_FhEs@lK\\vDdDrAzEBbAl@AdCyI~Fq@~AhDjH@zD}A`GlAfJwAnDiGxBnBhTiNl^dTdQt@dFMbO`CzFrPpLxFqBpJ_HbD}EpEMhY{TzEsA_@wHr@yA~EsAlLiIlEBvQzLzLrg@_[x`@q`@xQig@xx@eBvNsGxI_BpGeZsEAoHdAgAe@aEeK_HyAcFhCiX_@y@kSgCwHnM_EjLWdJsEuAZwZ`EcZsFuFcHqAqNdRyMw@kIxQaP~q@qA~LApl@\n_cfcByakbNzCmCxE_A@mJ_A?yJ|JaBvG^bC~Ao@b@mD\namdcBap{aNEfA|@R`FcEnOkRCiA}@K{CxBkQnT\norecBuyzaNE`Av@X|KiEbNaHxCoBHaAeAYiYnLgEjD\nycjdBqx{aNyLuCgHkM`DiKdFgJmCgUvD}Dv@}I|CuBJiZqAiO|JkJ}@uOeDk@K{@nMee@`@{XkMol@RkDrC}D`GiD`N_@|BlH|JbH}@tMfJnFfCvIdBpB`Gdb@bO~BzOae@hj@pFvLuIvCgDn@cIqHw@_DaBnNuC`DkBjAsBg@yBnCaBrC}FtGwErL_BpD`CrLCzCjCtCkArGgMrFcGdDOvCjBhJAb@fExB|Da@bI|BnBaJnByCtFQhJcCnFqBtRyVvBoLlCyZD_FdGsFwAyFA}EzGyOOtE|KmDzF}CrKLfJcArIpAlG{C`KxArJ`B~A~Dp@@nIfIrPd@vCg@rC}IzCuAhCoAg@cHt@eC~AyEn@mJoAeDsBsL`D_FqCgDlCoOiC}EzBoO@oDdGiIbVyInMiE`N_E~B\nq}fdBmryaNgTaCkD_VoGOMaIbF_@~AeL`EsG`UdCvDiQxCtDzLdHiNvQzJvFtCoA`@sElF}HzY~@rAfAuAnD_GnE_B`FyKvGuHcDaJdAuJkDqGlBeBbLfDzB]`G\nalidB{kvaNo[iUi@yKiGKuNkUwMgOCeXdGg@DuG|GGIuE{Go@qDuKaS_A`@uJdj@wG`@_LvHi@|Nho@tVBR|WlKdAcIpg@hKdPwVx`@\nipldBkluaNkWiI`CmXoXeMmOkS|MaBnDfGzT`EVpOn@jB~BPrRad@nTLpPkBpCni@k_@~a@eP`@\nelycBy{f`NaU}FmF|AkDs@}@cF\\{L{@cAuKZkF}BgErC_B@qDuBmKy]f@cC~CmBqAmKaBuCaGeDa@yAhB}O~ImFzDO`G}H~PcFiC_GMeEfDeL{FqL?gFtGyNnDsOAuGxDcLnGeLbD}@|CcDsHuNmFeCe@uCtEsP`EaGtBBpEjE|DpPdE`@bQ`IlDfLGdNnEzFe@nHpAnIbKfSUfHoG~IkEvAgTjBuFdG{Bl@uHzTVvBbGbClK`KUxCkCpDlFlD~@`CaA`H_JtFmE~GhDvB~D`GjB|KxJlIe@bB{H|DnEnLC|AgEpDaC~EsBv@\na}ceBwvb_N{Dm@fA{RsGa@wEy[_AaAmP|DqGlHgHrANzDv@h@rGM|EqAfD~CqHdOsCtAwAJgHcEwEgI{AaO`@cEhEeGzCt@hAa@`A{EuAeCvDmDvEiC~FeAtNnBzWkQxByDeLcMqHpHuM_DnMuV{DgHh@sDfEsEYyHaFsRoT_WcD{GbA}OrDcFvAkNhD_ElKaDfGUrDhF`G@z@_GzFyO``@_GjFmY`JeEbZfM`KgFvG_LtKiLrM`BlCxBiAzGzDFgBnIuCtB`CnV~NpF{EvTsAj[}F~@oCi@mB{C_BiQsK`@uEhB?jf@{Bd@IbJg@x@iDq@cBeHuC`@ErArBhDQfIkFfOsHxDtDfM|Iv@_A`GhIjCP~CuIlDQbBtBvHaJjJ{E[kAwFnGgFJaAoJImFiG`A{EgA_BtBeC`CvA`CeDeAuL{AyAsSvDzBhQaBViCaAmAn@oAxMB`p@wPYwE`KqJgGuBlB{BbHnJrF_@lB{Dl@SbIzGvEwKtYeAr@\nsrldBw~d_Nwg@_e@V}TzEgs@~Ji@fRvAb[_EfZ}JjBeXt_@yYnFtDnAMn@_VbRiEdQaB~HwIhKmDnR_Nng@cYdEfGto@nb@tGzU\\rGwOtb@mElHmQ|GdAlRq]dHwIU_EaCeFZy@dDmSxBkAcFdAwDkEWeBxI{D`EuEpBcNv@aNlDef@~UgOp@kObCF~YoAxHmi@pU\nsuvdB_yb_NuE}BiA_SqEUyEtH_M[aGsd@cD?gPjXoBhAmOL}Bc^iAd@i@~MsIKeBcbANiMlH]b@xEfAXr@kJjFoDtFEvMtDdWfMdEwBbBfC`Qe@rHhC`CkDN}CeEaCgA}D_KHo@uMiLJaByAaNyBcKvDeVJmRmLA{AzEuJjIzAxCkBzHsKlCiIB}EsCeEfDeFnGUbAaIbEeB~EK~AnBxB|MjDG~CaMrEs@lC~EvJrIbAlEGjOvC|]lBHn@}CtA_@`ALdCnF|FqAaAq_@rA{_Aw@k@qIr@kDaNmEyEfPwAzbB_]hDvXk@~IaElC|IbJ\\nDuIfg@wGps@JvE~@j@^~~@m@j`@kGbFkNpB]}EvFmW]sAuBKiT`o@_NjToFvAiDaCaBmE}Ei@aAr@eA`GkB|@{ANiF}ByI|E\nsesdBi|b_N}MkMBwA~HiHx`@gNrI|O{YvLwK~I\n{w}dBu_y~M{EoGL{Gz@iLjCeGjDw@^eBuMyFnBs_@fIUdAcGfCuDwBwBePlAcCoA_@oIxHuHHgD_AsDoLgDtD{I_B}CgUpIrNsRh@cg@k@eRjS|@WbJtArJzGRp@i@tAcSiBkHvW~CfC_Cjg@s@_AeEaV{GeVu@yCkFgB}LgGhDqFwMlBcNLoIhH_IdJfMxU`DpStIyC|P`P`OaChKpAjCvJwEVsKoLiThJyA]oFlTaQtE~D~@CjG{XzS`MhGnX_EfC@tAhI_ArLvGf@xb@a^rBaKi@kGrBaA`DhJt[qYdTtC|FrYeNjDbJmW~VZbElATvHuGjRgKrHsLhEuN|OqBjCXbA{EhCs@`X{CnJb@vBtD?|TiFd\\N~OiFrICrJqFjF{KfAmCtDmRdAwRjb@qThJ}IlI}N|EgNwAiDzRwoACgKtE\nu~ceBmaw~MwVkHlKcUmI_QzCwKjIlD`A]pFsVqBqT|@cGnJ}KjIKxFdCzGaGIuE{@s@yg@\\iMoL_HgDnEqD`GgUdMi~@tNiR`FwDrSeJbFjAcBlx@FvH`CxEqAnEyC`BwHDo@tCtVrFQnOdArGGrF}C|G]zLn@j@hLAc@bEqMjNsEjDwNnFbBpCzRcCsIvJcX|h@f@`AbGRf@dGrFzOyLvEeVlB\nicmeBovy~MxH{[zA_QbMsRrIcJkGjZTdCpCClFaEhBd@vFqDlFu@fA\\jB~HmCdAGjA~M|Dj@hCs@fG{DpLkMhC{EeDsEbHqL{AsD`BkDk@sPtB\n{xreBsgl~McD_A|@uSrBuG}@wX|LiBbHiS`L{@nC~CdFe@lDyF`@{HbQeCjAhFlG]R_K|AwI~LsSfHkAhAiAvEgKWuB}d@qIkBmBnI}EhK{AnSmIvEnEvFG|XhExFiBKkHtDiOjhAoUqCrY`JfJcIpCr@hPoFU_LyElAiGoBiAiI`KeJlGyBbAgJH_AlAqFUQdDsf@kKG|EwAlF?~RtBrQ{BbFqIfHi@rEzD|BiJzJkCdJcBvQcFxDyPoKVaIzQuB|FiNQcAyJp@kE}@_MlCyJj@cHxKiPr@k@~CLzOsB~WzG`DIjFcUrC}B}AyE?uIrF\nytebB}q_~Mh@kb@aE[aR|F_Ac@yAgIL{FhAgC~EeAtBcFe@cA{FWmCkF`RkZyAgKsBc@kOjPuFmP~IsNwFsFiJjBqK{Qj@}ExAcA|Oe@lBtElUcD|B~F`Nh@v@jI_B`GaGfH|BdCdRcE~UyBDjPnGw@fC_EjVMpGpClElEXlTgOzg@kDzE{_@|^uHvC_]hA\ncbxaBmig}MkNeSaLq|@pYsPvIyHhFs@dFbInCjNbPl@V`MyAfEP`IkGrM^hGy@bEyUvPoJtE\ncvebBat}|MaFOyDmJ\\aJ}EgOwCqDeEu@kDjEzDdFnDGkCvCyLnGqLcS}DkDmEm@u@|@jA`DmAnDqEz@mNxPsJp@gReF_OdByP_LmIo@uDgB?cGiHoc@pKqNzW`DdElIbCYwAqNrAgGbO}P|HeD`JaKpB{FfFeHpDcWpC|@`Jzt@cEzFiH`CPpCbH`A`UmCpQgEeD_L_F}FnB}G~GoDnXzZrCnI`DbMaA`Mz@xa@}@pLzDfX_AdFaFzC\nsebbB_`s|MmEiAeE}RlXsWx@aKwDKq^p^eNoVzrBi}BdCnCtEx@tKcCfGvOxHjK~@`Dqx@bd@iM?@jLo]nj@fDvGfEh@tNsCMyEbGmBx@hFcCpCp@hDwMlJeOgAcNvTkFzB\nas|aBegh|MyLkNaNoBqAlAsBqCzDkFrEkLoGcSaK_S_CcXtEiJ_@}Aj@kA{@cDlLmCdEyHrL|CdAhMaC`@iAbFFjJfBhHH|EsCfHpHvIbJ|Cx@wCmE{RnIyRnBaJrCgCpKbAj@qFtBaCpH_DtAiKjDyH|BkBp@tDiBh^p@h@fHO_Izm@oGlPoAn@cEdd@w@xBqJdJcCoCuWlJ\ng`zaBagj|Mq@eEZiEjE{@xCv@x@kK|DqKxKb@`HkAvA}Ec@uJtLsGlFxD}FtOyFhGiDhJ}CnS{c@lB\nmfkbB__a|Ma~@m@{XkDkA{I_MuZxmAmM`RuFtHZ~d@aCxJeJtLcEl_@s@xGeWpE|NfE|DvEfOePFoBlGn@bBg@h@mrAxe@aOfKsEnJ\ngfscBe|t{MuY_PyIeBcTkBeNzBqIqEsYYiAwCf@ieAm@kN_Lqj@yNkDt@aK|f@gF~NaDxD}_@~o@fE`\\~LlK`@vViAfUaCcBmUhNeMrg@UfCkMlKgOdEmJv@kFgC_BZqBfEgAbByFGgCkDkDtEsXtN`FhDi@nDaD~@kOoC{Ga@uEdAgSvQkH~IcApIwWbKf@`C{XuBcOvKnLcCtCiB|TgMtm@B|U{@~KeO|w@e[`i@eGrAmGrJwAfFqo@bkAePzEsg@loAgf@fdA";

function doPost(e) {
  var lock = LockService.getScriptLock();
  try {
    var d = JSON.parse(e.postData.contents);
    // Answered with ok, so that phones with an older app drop these records instead of sending them again.
    if (isExempt(d.name, d.designation)) return out({ ok: true, saved: 0, exempt: true });
    lock.waitLock(20000);
    var ss = SpreadsheetApp.openById(SHEET_ID);
    var recs = d.records || [d];               // the app may send several queued records at once
    var gone = leftPerson(leftList(ss), d);
    if (gone) {                                // records taken before the retirement and sent late are still kept
      recs = recs.filter(function (r) { return gone.from && r && Utilities.formatDate(new Date(Number(r.time) || Date.now()), TZ, 'yyyy-MM-dd') < gone.from; });
      if (!recs.length) return out({ ok: true, saved: 0 });   // ok, so that the phone drops them
    }
    var log = ss.getSheetByName('Sheet1') || ss.getSheets()[0];
    var rows = [], last = null, area = d.area === 'out' ? OUTSIDE : '', newest = 0;
    recs = recs.filter(function (r) {
      if (!r || !isFinite(r.lat) || !isFinite(r.lon)) return false;
      var inside = inForest(Number(r.lat), Number(r.lon), Number(r.acc) || 0), t = Number(r.time) || Date.now();
      if (d.area !== 'out' && t >= newest) { newest = t; area = inside ? INSIDE : OUTSIDE; }
      return inside;
    });
    recs.forEach(function (r) {
      var t = new Date(Number(r.time) || Date.now());
      rows.push([clean(d.name), clean(d.designation),
        Utilities.formatDate(t, TZ, 'dd-MM-yyyy'), Utilities.formatDate(t, TZ, 'HH:mm:ss'),
        Number(r.lon), Number(r.lat), Math.round(Number(r.acc) || 0), clean(d.device)]);
      last = { t: t, lat: Number(r.lat), lon: Number(r.lon) };
    });
    if (rows.length) {
      var at = log.getLastRow() + 1;
      ensureRows(log, at + rows.length - 1);
      log.getRange(at, 1, rows.length, rows[0].length).setValues(rows);
    }
    updateStaff(ss, d, last, area);
    // The records are saved by now, so a failed clean-up must not make the phone send them again.
    try { dailyCleanup(ss, log); } catch (x) { console.error('Clean-up failed: ' + x); }
    return out({ ok: true, saved: rows.length });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  } finally {
    try { lock.releaseLock(); } catch (x) {}
  }
}

function doGet() { return out({ ok: true, service: 'ATR-DBMS live record', keepDays: KEEP_DAYS, exempt: 'Admin, Field Director, DFO, FDO', retired: 'not recorded', area: 'only inside the compartment boundaries' }); }

/** Posts whose location is not recorded. Keep in step with LiveService.exempt in the app. */
function isExempt(name, designation) {
  var admin = /^\s*admin\s*$/i;
  if (admin.test(String(name || '')) || admin.test(String(designation || ''))) return true;
  var post = String(designation || '').toUpperCase().replace(/[^A-Z]/g, '');
  return /^(FD|FIELDDIRECTOR|DFO|FDO|DISTRICTFORESTOFFICER|DIVISIONALFORESTOFFICER|FORESTDIVISIONALOFFICER)$/.test(post);
}

var forestRings = null;
/** The outline as rings of [x, y] in metres. */
function rings() {
  if (forestRings) return forestRings;
  return forestRings = FOREST.split('\n').map(function (s) {
    var ring = [], i = 0, at = [0, 0];
    while (i < s.length) {
      for (var k = 0; k < 2; k++) {
        var v = 0, shift = 0, b;
        do { b = s.charCodeAt(i++) - 63; v |= (b & 31) << shift; shift += 5; } while (b >= 32);
        at[k] += v & 1 ? ~(v >> 1) : v >> 1;
      }
      ring.push(metres(at[0] / 1e5, at[1] / 1e5));
    }
    return ring;
  });
}
function metres(lat, lon) { return [lon * 106790.6, lat * 110600]; }

/** True when the location is surely inside the compartment boundaries. A rough location (accuracy over 100 m) near the
 *  boundary counts as outside. Keep in step with ForestArea.inside in the app. */
function inForest(lat, lon, acc) {
  var p = metres(lat, lon), x = p[0], y = p[1], inside = false, near = Infinity;
  rings().forEach(function (r) {
    for (var i = 1; i < r.length; i++) {
      var a = r[i - 1], b = r[i], dx = b[0] - a[0], dy = b[1] - a[1];
      if ((a[1] > y) !== (b[1] > y) && x < a[0] + dx * (y - a[1]) / dy) inside = !inside;
      var t = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / (dx * dx + dy * dy || 1)));
      var ex = a[0] + t * dx - x, ey = a[1] + t * dy - y;
      near = Math.min(near, ex * ex + ey * ey);
    }
  });
  return inside && (acc <= 100 || Math.sqrt(near) >= acc);
}

function letters(v) { return String(v == null ? '' : v).toUpperCase().replace(/[^A-Z]/g, ''); }

/** "Forest Beat Officer" = "FBO". The same rule as samePost_ in LoginLog.gs. */
function postKey(v) {
  var d = letters(v), l = [['WATCHER', /^(BASE)?(CAMP)?WATCH?[AE]R$/], ['FBO', /^FBO$|BEATOFFICER/], ['DYRO', /^DY?RO$|DEPUTYRANGE/], ['FSO', /^FSO$|SECTIONOFFICER/],
    ['FRO', /^FRO$|RANGEOFFICER/]].filter(function (x) { return x[1].test(d); })[0];
  return l ? l[0] : d;
}

/** Retired officers in the rows of the Employee Database: [{id, name, post, from, twin}]. twin: somebody in service has the same name and post. */
function findLeft(values, today) {
  var h = values[0].map(function (x) { return String(x).trim(); });
  var col = function (r, n) { var i = h.indexOf(n); return i < 0 ? '' : String(r[i]).trim(); };
  var all = values.slice(1).filter(function (r) { return letters(col(r, 'Name')); }).map(function (r) {
    var m = /^(\d{1,2})[-\/](\d{1,2})[-\/](\d{4})$/.exec(col(r, 'Status from'));
    var from = m ? m[3] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[1]).slice(-2) : '';
    return { id: col(r, 'ID No'), name: letters(col(r, 'Name')), post: postKey(col(r, 'Designation')), from: from,
      left: LEFT_SERVICE.indexOf(col(r, 'Duty status')) >= 0 && from <= today };
  });
  return all.filter(function (p) { return p.left; }).map(function (p) {
    return { id: p.id, name: p.name, post: p.post, from: p.from, twin: all.some(function (q) { return !q.left && q.name === p.name && q.post === p.post; }) };
  });
}

/** The retired officer this phone belongs to, or null. With a twin in service only the ID No decides. */
function leftPerson(list, d) {
  var name = letters(d.name), post = postKey(d.designation), id = String(d.empId || '').trim();
  return list.filter(function (p) { return p.name === name && (id && id === p.id || !p.twin && p.post === post); })[0] || null;
}

/** Retired officers, read from the Employee Database at most every LEFT_MINUTES minutes. A failure never stops the
 *  records of the others: the last list that could be read is used. */
function leftList(ss) {
  var cache = CacheService.getScriptCache(), hit = cache.get('left');
  if (hit) return JSON.parse(hit);
  var list;
  try {
    var sheet = SpreadsheetApp.openById(EMPLOYEE_SHEET_ID).getSheetByName('employee data');
    list = findLeft(sheet.getDataRange().getDisplayValues(), Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd'));
    cache.put('leftBefore', JSON.stringify(list), 21600);
    markStaff(ss, list);
  } catch (x) {
    console.error('Retired officers not read: ' + x);
    list = list || JSON.parse(cache.get('leftBefore') || '[]');
  }
  cache.put('left', JSON.stringify(list), LEFT_MINUTES * 60);
  return list;
}

/** Column "Tracking" of the Staff tab: "Stopped" for retired officers, blank for the others. */
function markStaff(ss, list) {
  var sh = ss.getSheetByName('Staff'), last = sh ? sh.getLastRow() : 0, at = 8 + PLACE_COLS.length;
  if (last < 2) return;
  ensurePlaceCols(sh);
  if (sh.getMaxColumns() < at) sh.insertColumnsAfter(sh.getMaxColumns(), at - sh.getMaxColumns());
  var v = sh.getRange(1, 1, last, at).getValues();
  var marks = v.map(function (r, i) { return [i ? (leftPerson(list, { name: r[0], designation: r[1], empId: r[at - 2] }) ? 'Stopped' : '') : 'Tracking']; });
  if (marks.some(function (m, i) { return m[0] !== v[i][at - 1]; })) sh.getRange(1, at, last, 1).setValues(marks);
}

/** Makes sure the sheet has at least `need` rows; writing below the last row of the grid fails. */
function ensureRows(sh, need) {
  var max = sh.getMaxRows();
  if (need > max) sh.insertRowsAfter(max, need - max + 500);
}

/** Runs the clean-up once a day. The day is noted first, so a failure is retried the next day, not on every record. */
function dailyCleanup(ss, log) {
  var props = PropertiesService.getScriptProperties();
  var today = Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd');
  if (!KEEP_DAYS || props.getProperty('lastCleanup') === today) return;
  props.setProperty('lastCleanup', today);
  var n = deleteBefore(ss, log, daysBefore(today, KEEP_DAYS));
  if (n) console.log('Clean-up deleted ' + n + ' old entries');
}

/** `days` days before `day` (yyyy-MM-dd). */
function daysBefore(day, days) { return new Date(Date.parse(day) - days * 86400000).toISOString().slice(0, 10); }

/** Date cell as yyyy-MM-dd, or '' when it is not a date. */
function dayOf(v, tz) {
  if (v instanceof Date) return Utilities.formatDate(v, tz, 'yyyy-MM-dd');
  var m = /^(\d{2})-(\d{2})-(\d{4})$/.exec(String(v).trim());
  return m ? m[3] + '-' + m[2] + '-' + m[1] : '';
}

/** Run by hand, only with the office's yes: how many saved records are outside the forest. Changes nothing. */
function countOutside() { return outside_(false); }
/** Run by hand, only with the office's yes: deletes the saved records outside the forest. */
function deleteOutside() { return outside_(true); }
function outside_(remove) {
  var lock = LockService.getScriptLock(), stop = Date.now() + 270000;   // Google stops a run after 6 minutes
  lock.waitLock(30000);                        // no phone writes meanwhile; it sends again later
  try {
    var log = SpreadsheetApp.openById(SHEET_ID).getSheetByName('Sheet1'), n = log.getLastRow() - 1;
    var v = log.getRange(2, 5, n, 3).getValues(), all = 0;
    var old = v.map(function (r) { return r[0] !== '' && r[1] !== '' && isFinite(r[0]) && isFinite(r[1]) && !inForest(Number(r[1]), Number(r[0]), Number(r[2]) || 0); });
    for (var end = n - 1; end >= 0; end--) {   // runs of rows, from the bottom up
      if (!old[end]) continue;
      var start = end;
      while (start > 0 && old[start - 1]) start--;
      if (remove && Date.now() > stop) { console.log('Time is up: run it again for the rest.'); break; }
      if (remove) log.deleteRows(start + 2, end - start + 1);
      all += end - start + 1;
      end = start;
    }
    // the last position of each person in the Staff tab is a copy of such a record
    var staff = SpreadsheetApp.openById(SHEET_ID).getSheetByName('Staff'), m = staff.getLastRow() - 1, copies = 0;
    staff.getRange(2, 5, m, 2).getValues().forEach(function (r, i) {
      if (r[0] === '' || r[1] === '' || inForest(Number(r[0]), Number(r[1]), 0)) return;
      copies++;
      if (remove) staff.getRange(i + 2, 5, 1, 2).clearContent();
    });
    console.log(copies + ' last positions in the Staff tab are outside' + (remove ? ', emptied' : ''));
    console.log(all + ' of ' + n + ' records are outside the forest' + (remove ? ', deleted' : ''));
    return all;
  } finally { lock.releaseLock(); }
}

/** Deletes the entries dated before `cutoff` (yyyy-MM-dd). Rows without a readable date are kept. */
function deleteBefore(ss, log, cutoff) {
  var lastRow = log.getLastRow();
  if (lastRow < 2) return 0;
  ensureRows(log, lastRow + 1);                // a sheet cannot lose all its rows below the header
  var tz = ss.getSpreadsheetTimeZone();
  var old = log.getRange(2, 3, lastRow - 1, 1).getValues().map(function (r) {
    var day = dayOf(r[0], tz);
    return day !== '' && day < cutoff;
  });
  var n = 0;
  // Late records from offline phones are not in date order, so delete each run of old rows, from the bottom up.
  for (var end = old.length - 1; end >= 0; end--) {
    if (!old[end]) continue;
    var start = end;
    while (start > 0 && old[start - 1]) start--;
    log.deleteRows(start + 2, end - start + 1);
    n += end - start + 1;
    end = start;
  }
  return n;
}

var PLACE_COLS = ['Place of working', 'Division', 'Range', 'Section', 'Beat', 'Employee ID No'];

/** Place values sent by the app, or null from app versions that do not send them. */
function placeRow(d) {
  if (d.place === undefined) return null;
  return [d.place, d.division, d.range, d.section, d.beat, d.empId].map(clean);
}

/** Adds the place-of-working headers to a Staff tab made before they existed. */
function ensurePlaceCols(sh) {
  var need = 7 + PLACE_COLS.length;
  if (sh.getMaxColumns() < need) sh.insertColumnsAfter(sh.getMaxColumns(), need - sh.getMaxColumns());
  var head = sh.getRange(1, 8, 1, PLACE_COLS.length);
  if (head.getValues()[0].join('|') !== PLACE_COLS.join('|')) head.setValues([PLACE_COLS]);
}

/** Column "Area" of the Staff tab, after "Tracking": inside or outside the forest at the last report. */
function ensureAreaCol(sh, at) {
  if (sh.getMaxColumns() < at) sh.insertColumnsAfter(sh.getMaxColumns(), at - sh.getMaxColumns());
  if (sh.getRange(1, at).getValue() !== 'Area') sh.getRange(1, at).setValue('Area');
}

function updateStaff(ss, d, last, area) {
  var sh = ss.getSheetByName('Staff');
  if (!sh) { sh = ss.insertSheet('Staff'); sh.appendRow(['Name', 'Designation', 'Registered on', 'Last seen', 'Last latitude', 'Last longitude', 'Device ID']); }
  ensurePlaceCols(sh);
  var place = placeRow(d), areaCol = 9 + PLACE_COLS.length;
  ensureAreaCol(sh, areaCol);
  var now = Utilities.formatDate(new Date(), TZ, 'dd-MM-yyyy HH:mm');
  var seen = last ? Utilities.formatDate(last.t, TZ, 'dd-MM-yyyy HH:mm') : '';
  var ids = sh.getRange(1, 7, Math.max(sh.getLastRow(), 1), 1).getValues();
  for (var i = 1; i < ids.length; i++) {
    if (String(ids[i][0]) === String(d.device)) {
      sh.getRange(i + 1, 1, 1, 2).setValues([[clean(d.name), clean(d.designation)]]);
      if (place) sh.getRange(i + 1, 8, 1, place.length).setValues([place]);
      if (last) sh.getRange(i + 1, 4, 1, 3).setValues([[seen, last.lat, last.lon]]);
      if (area === OUTSIDE) sh.getRange(i + 1, 5, 1, 2).clearContent();   // no position of a person outside the forest
      if (area) sh.getRange(i + 1, areaCol).setValue(area);
      return;
    }
  }
  var in_ = last && area !== OUTSIDE;
  sh.appendRow([clean(d.name), clean(d.designation), now, seen, in_ ? last.lat : '', in_ ? last.lon : '', clean(d.device)]
    .concat(place || PLACE_COLS.map(function () { return ''; }), ['', area]));
}

function clean(v) { v = String(v == null ? '' : v).slice(0, 120); return /^[=+\-@]/.test(v) ? "'" + v : v; }
function out(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }

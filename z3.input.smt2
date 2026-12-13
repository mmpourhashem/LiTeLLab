(set-option :produce-unsat-cores true)
(set-option :smt.core.minimize true)
(declare-const costHSum Real)
(declare-const costHAvg Real)
(declare-const costLSum Real)
(declare-const i_loop (_ BitVec 12))
(declare-const in_loop (_ BitVec 12))
(assert (= in_loop (bvshl (bvnot (_ bv0 12)) i_loop)))
(assert (and (bvuge i_loop (_ bv1 12)) (bvule i_loop (_ bv10 12))))

(define-fun getbit ((x (_ BitVec 12)) (index (_ BitVec 12))) (_ BitVec 1)
    ((_ extract 0 0) (bvlshr x index)))
    
(define-fun loopConF ((x (_ BitVec 12))) Bool
    (= (getbit x i_loop) ((_ extract 11 11) x))) ;; k+1 ~ i_loop

(define-fun next ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
    (= ((_ extract 10 0) fap) ((_ extract 11 1) A)))
		
(define-fun yesterday ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
    (= fap (bvshl A (_ bv1 12))))
		
(define-fun zeta ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
    (= fap (bvor (bvshl A (_ bv1 12)) (_ bv1 12))))

(define-fun until ((fap (_ BitVec 12)) (A (_ BitVec 12)) (B (_ BitVec 12))) Bool
	(and
		(= ((_ extract 10 0) fap) (bvor ((_ extract 10 0) B) (bvand ((_ extract 10 0) A) ((_ extract 11 1) fap))))
		(= #b1 (bvor ((_ extract 11 11) A) ((_ extract 11 11) B) (bvnot ((_ extract 11 11) fap))))
		(= #b1 (bvor (bvnot ((_ extract 11 11) B)) ((_ extract 11 11) fap)))
		(or (= #b0 ((_ extract 11 11) fap))
			(= #b1 (bvredor (bvand ((_ extract 10 1) B) ((_ extract 10 1) in_loop)))))))
		
(define-fun release ((fap (_ BitVec 12)) (A (_ BitVec 12)) (B (_ BitVec 12))) Bool
	(until (bvnot fap) (bvnot A) (bvnot B)))

(define-fun since ((fap (_ BitVec 12)) (A (_ BitVec 12)) (B (_ BitVec 12))) Bool
	(and
		(= ((_ extract 0 0) fap) ((_ extract 0 0) B) )
		(= ((_ extract 11 1) fap) (bvor ((_ extract 11 1) B) (bvand ((_ extract 11 1) A) ((_ extract 10 0) fap))))))

(define-fun trigger ((fap (_ BitVec 12)) (A (_ BitVec 12)) (B (_ BitVec 12))) Bool
	(since (bvnot fap) (bvnot A) (bvnot B)))

(define-fun alw ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
	(= fap ((_ repeat 12) (bvredand A))))

(define-fun som ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
	(= fap ((_ repeat 12) (bvredor A))))

(define-fun alwf ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
	(until (bvnot fap) #b111111111111 (bvnot A)))

(define-fun alwp ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
    (since (bvnot fap) #b111111111111 (bvnot A)))

(define-fun somp ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
    (since fap #b111111111111 A))

(define-fun somf ((fap (_ BitVec 12)) (A (_ BitVec 12))) Bool
	(until fap #b111111111111 A))

(define-fun bviff ((A (_ BitVec 12)) (B (_ BitVec 12))) (_ BitVec 12)
    (bvxnor A B))

(define-fun bvimpl ((A (_ BitVec 12)) (B (_ BitVec 12))) (_ BitVec 12)
    (bvor (bvnot A) B))
(declare-const otl_uc_f1_0 (_ BitVec 12))
(declare-const uc_ap_1 (_ BitVec 12))
(declare-const uc_ap_2 (_ BitVec 12))
(declare-const otl_uc_f3_0 (_ BitVec 12))
(declare-const otl_uc_f4_0 (_ BitVec 12))
(declare-const otl_uc_f4_1 (_ BitVec 12))
(declare-const uc_ap_3 (_ BitVec 12))
(declare-const otl_uc_f5_0 (_ BitVec 12))
(declare-const uc_ap_4 (_ BitVec 12))
(declare-const uc_ap_5 (_ BitVec 12))
(assert (! (and
(= otl_uc_f1_0(bvimpl uc_ap_1 uc_ap_2))(= ((_ extract 0 0) otl_uc_f1_0) #b1)
(loopConF uc_ap_2)(loopConF uc_ap_1)(loopConF otl_uc_f1_0)
) :named f1))
(assert (! (and
(= ((_ extract 0 0) uc_ap_1) #b1)
(loopConF uc_ap_1)
) :named f2))
(assert (! (and
(= otl_uc_f3_0 (bvnot uc_ap_2))(= ((_ extract 0 0) otl_uc_f3_0) #b1)
(loopConF uc_ap_2)(loopConF otl_uc_f3_0)
) :named f3))
(assert (! (and
(somf otl_uc_f4_0 uc_ap_3)(next otl_uc_f4_1 otl_uc_f4_0)(= ((_ extract 0 0) otl_uc_f4_1) #b1)
(loopConF uc_ap_3)(loopConF otl_uc_f4_0)(loopConF otl_uc_f4_1)
) :named f4))
(assert (! (and
(until otl_uc_f5_0 uc_ap_4 uc_ap_5)(= ((_ extract 0 0) otl_uc_f5_0) #b1)
(loopConF uc_ap_5)(loopConF uc_ap_4)(loopConF otl_uc_f5_0)
) :named f5))
(check-sat)
(get-unsat-core)

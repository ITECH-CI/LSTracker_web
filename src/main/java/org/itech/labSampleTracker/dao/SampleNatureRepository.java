package org.itech.labSampleTracker.dao;

import java.util.List;
import java.util.Optional;

import org.itech.labSampleTracker.entities.SampleNature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SampleNatureRepository extends JpaRepository<SampleNature, Integer> {

	/** Correspondance d'un texte saisi : code exact, casse et espaces ignorés. */
	@Query(value = "SELECT * FROM sample_nature WHERE code = UPPER(TRIM(:value))", nativeQuery = true)
	Optional<SampleNature> findByEnteredValue(@Param("value") String value);

	Optional<SampleNature> findByCode(String code);

	/** Tout le référentiel, dans l'ordre d'affichage. */
	@Query("SELECT n FROM SampleNature n ORDER BY n.displayOrder, n.label")
	List<SampleNature> findAllOrdered();

	@Query(value = "SELECT COUNT(*) FROM sample WHERE sample_nature_id = :id", nativeQuery = true)
	long countSamples(@Param("id") Integer id);

	/** Textes de nature non reconnus par le référentiel, avec leur nombre d'échantillons. */
	@Query(value = "SELECT value, sample_count FROM sample_nature_unrecognized ORDER BY sample_count DESC, value",
			nativeQuery = true)
	List<Object[]> findUnrecognized();
}

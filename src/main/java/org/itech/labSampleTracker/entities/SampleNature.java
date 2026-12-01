package org.itech.labSampleTracker.entities;

import java.io.Serializable;
import java.util.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Nature du prélèvement (DBS, sang total, plasma…). Référentiel administrable :
 * un élément se désactive, il ne se supprime pas (docs/API_REFERENTIELS.md).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "sample_nature")
public class SampleNature implements Serializable {

	private static final long serialVersionUID = 1L;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Integer id;

	/** Valeur envoyée par le mobile dans sample_nature ; en majuscules, unique. */
	@Column(name = "code", nullable = false, length = 50)
	private String code;

	@Column(name = "label", nullable = false, length = 100)
	private String label;

	@Column(name = "is_active", nullable = false)
	private Boolean isActive = Boolean.TRUE;

	@Column(name = "display_order", nullable = false)
	private Integer displayOrder = 0;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Date createdAt;

	/** Code normalisé : sans espaces en début et en fin, en majuscules. */
	public static String normalizeCode(String raw) {
		if (raw == null) {
			return null;
		}
		String c = raw.trim().toUpperCase(java.util.Locale.ROOT);
		return c.isEmpty() ? null : c;
	}
}

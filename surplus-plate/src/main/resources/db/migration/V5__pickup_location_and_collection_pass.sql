ALTER TABLE donations ADD COLUMN latitude DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90);
ALTER TABLE donations ADD COLUMN longitude DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180);
ALTER TABLE donations ADD CONSTRAINT donation_coordinate_pair CHECK ((latitude IS NULL) = (longitude IS NULL));
ALTER TABLE rescues ADD COLUMN collection_token VARCHAR(64) UNIQUE;
